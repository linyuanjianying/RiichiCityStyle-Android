-- Offline regression for the unattended Lua adapter (LuaJ 3.0.1).
-- Uses only table-backed fakes; no game code, no device I/O.
local PAYLOAD = assert(arg[1], 'payload path required')

local encoded, token = {}, 0
local function deepcopy(v)
  if type(v) ~= 'table' then return v end
  local o = {}
  for k, x in pairs(v) do o[k] = deepcopy(x) end
  return o
end
Json = {
  encode = function(v)
    assert(v ~= nil, 'nil json')
    token = token + 1
    local k = 'j' .. token
    encoded[k] = deepcopy(v)
    return k
  end,
  decode = function(k)
    assert(encoded[k], 'unknown json token ' .. tostring(k))
    return deepcopy(encoded[k])
  end
}
local files = {}
csharp = {
  PlayerPrefs = {
    GetString = function() return '' end,
    SetString = function() end,
    Save = function() end
  },
  Application = { persistentDataPath = '/auto-test' },
  System = { IO = { File = {
    ReadAllText = function(path) return files[path] end,
    WriteAllText = function(path, text) files[path] = text; return true end
  } } }
}
UnityEngine = { Time = { realtimeSinceStartup = 100 } }

EMjActionType = { ActionCheck = 1, ActionPass = 19, ActionPeng = 5, ActionChiHu = 7 }
EGameType = { Normal = 'normal' }
EMjLiZhiOperate = { Normal = 0 }
EModelType = { Player = 'player', NormalGame = 'normal' }

local listeners = {}
local broadcasts = {}
Event = {
  AddListener = function(name, fn) listeners[name] = fn end,
  Brocast = function(name, ...) broadcasts[#broadcasts + 1] = { name, ... } end
}
InternalEvt = { update_action_list = 'update_action_list', on_click_oper = 'on_click_oper' }

local calls = { outCard = {}, opts = {} }
local model = {
  ReqOutCard = function(self, flag, index, toIndex, riichi, operate, xuan)
    calls.outCard[#calls.outCard + 1] = {
      flag = flag, index = index, toIndex = toIndex, riichi = riichi, operate = operate
    }
  end,
  ReqGameOpt = function(self, action, card, idxs, group)
    calls.opts[#calls.opts + 1] = { action = action, card = card, idxs = idxs, group = group }
  end
}
GameModules = {
  ModelMgr = { GetModel = function() return model end },
  ProceMgr = { GetCurrProce = function() return { GetGame = function() return nil end } end }
}
local timerTick, timerStarted = nil, 0
Timer = {
  New = function(fn, duration, loop)
    timerTick = fn
    return { Start = function() timerStarted = timerStarted + 1 end }
  end
}
local _G = _G
local A = assert(loadfile(PAYLOAD))()

local function card(flag, index)
  return {
    flag = flag, index = index or 1,
    GetFlag = function(self) return self.flag end,
    GetIndexOfSet = function(self) return self.index end,
    IsOutCard = function() return false end,
    ShowCard = function() end
  }
end
local p1, p2, lastDraw = card(0x21, 1), card(0x25, 2), nil
lastDraw = p2
local localPlayer = {
  privateList = { p1, p2 },
  lastDrawCard = lastDraw,
  UpdateHandIndex = function() end,
  GetIsRealLiZhi = function() return false end,
  GetIsLiZhi = function() return false end,
  GetMoveIndexByOutCard = function(self, c) return 14 end
}
local gameTable = {
  GetLocalPlayer = function() return localPlayer end,
  GetLookPlayer = function() return localPlayer end,
  GetCurOperPlayer = function() return localPlayer end,
  OnLocalPlayerReqOutCard = function() end
}
local oper = { startOperate = true, waitingServer = false }
local game = {
  game_type = EGameType.Normal,
  isGameStart = true,
  GetGameTable = function() return gameTable end,
  IsTableHosting = function() return false end,
  SetIsSelectAction = function() end,
  GetComponent = function(self, path)
    assert(path == 'ProceStates/Game/Components/OperComponent', 'component path ' .. tostring(path))
    return oper
  end
}
GameModules.ProceMgr.GetCurrProce = function() return { GetGame = function() return game end } end

local cmdPath = '/auto-test/riichi_auto_cmd.json'
local ackPath = '/auto-test/riichi_auto_ack.json'
local function sendCommand(t)
  UnityEngine.Time.realtimeSinceStartup = UnityEngine.Time.realtimeSinceStartup + 1
  files[ackPath] = nil
  files[cmdPath] = Json.encode(t)
  A.autoTick()
  local raw = files[ackPath]
  assert(raw, 'missing ack')
  return Json.decode(raw)
end

-- 1. Normal tsumogiri discard selects the exact drawn tile.
local ack = sendCommand({ id = 101, expire = os.time() + 10, action = 'discard',
  flag = 0x25, low = 0x25, tsumogiri = true, riichi = false })
assert(ack.state == 'submitted', 'discard ack ' .. tostring(ack.state))
assert(#calls.outCard == 1 and calls.outCard[1].flag == 0x25 and calls.outCard[1].riichi == false,
  'discard call')

-- 2. Red-five riichi discard forwards the red flag and riichi flag.
oper.waitingServer = false
local red = card(0x105, 2)
localPlayer.privateList = { p1, red }
localPlayer.lastDrawCard = red
ack = sendCommand({ id = 102, expire = os.time() + 10, action = 'discard',
  flag = 0x105, low = 5, tsumogiri = true, riichi = true })
assert(ack.state == 'submitted', 'riichi ack')
assert(#calls.outCard == 2 and calls.outCard[2].flag == 0x105 and calls.outCard[2].riichi == true,
  'riichi call')

-- 3. Server action list choice is forwarded to the game's own click handler.
A.auto.actions = { { action = 5, card = 0x04, idxs = { 1, 2 }, group_cards = { 0x25, 0x25 } } }
ack = sendCommand({ id = 103, expire = os.time() + 10, action = 'choose', code = 5 })
assert(ack.state == 'submitted', 'choose ack')
assert(#broadcasts == 1 and broadcasts[1][1] == InternalEvt.on_click_oper
  and broadcasts[1][2] == 5 and broadcasts[1][3].idxs[1] == 1, 'choose broadcast')

-- 4. Pass uses the game's normal ActionCheck request.
ack = sendCommand({ id = 104, expire = os.time() + 10, action = 'pass' })
assert(ack.state == 'submitted', 'pass ack')
assert(#calls.opts == 1 and calls.opts[1].action == EMjActionType.ActionCheck, 'pass request')

-- 5. Missing tile is rejected rather than guessed.
oper.waitingServer = false
localPlayer.privateList = { p1 }
ack = sendCommand({ id = 105, expire = os.time() + 10, action = 'discard',
  flag = 0x29, low = 0x29, tsumogiri = false, riichi = false })
assert(ack.state == 'rejected' and ack.reason == 'tile_missing', 'tile missing rejection')

-- 6. Expired commands never execute.
local before = #calls.opts
ack = sendCommand({ id = 106, expire = os.time() - 20, action = 'pass' })
assert(ack.state == 'rejected' and ack.reason == 'expired' and #calls.opts == before,
  'expired command')


-- 7. Hand coordinates come from the game's own camera projection.
UnityEngine.Screen = { width = 1920, height = 1080 }
local cam = {
  WorldToScreenPoint = function(self, pos)
    return { x = pos.x, y = pos.y, z = 1 }
  end
}
game.GetLockCamera = function() return cam end
UnityEngine.Time.realtimeSinceStartup = UnityEngine.Time.realtimeSinceStartup + 1
p1.cardTrans = { position = { x = 960, y = 972, z = 0 } }
red.cardTrans = { position = { x = 1050, y = 972, z = 0 } }
localPlayer.privateList = { p1, red }
localPlayer.lastDrawCard = red
A.autoTick()
local coordRaw = files['/auto-test/riichi_auto_coords.json']
assert(coordRaw, 'missing coords file')
local coordPayload = Json.decode(coordRaw)
assert(coordPayload.screenW == 1920 and coordPayload.screenH == 1080, 'coord screen')
assert(#coordPayload.coords == 2, 'coord count')
assert(coordPayload.coords[1].flag == 0x21 and math.abs(coordPayload.coords[1].nx - 0.5) < 0.001
  and math.abs(coordPayload.coords[1].ny - 0.1) < 0.001 and coordPayload.coords[1].last == false,
  'first coord')
assert(coordPayload.coords[2].flag == 0x105 and coordPayload.coords[2].last == true,
  'drawn red five coord')

-- 8. The frame timer created during autoEnsure is wired to the real tick.
assert(type(A.auto.tick) == 'function', 'Auto.tick must be assigned')
assert(type(timerTick) == 'function' and timerStarted >= 1, 'Timer.New ticker started')
files[ackPath] = nil
local beforeOut = #calls.outCard
UnityEngine.Time.realtimeSinceStartup = UnityEngine.Time.realtimeSinceStartup + 1
files[cmdPath] = Json.encode({ id = 107, expire = os.time() + 10, action = 'discard',
  flag = 0x25, low = 0x25, tsumogiri = true, riichi = false })
localPlayer.privateList = { p1, p2 }
localPlayer.lastDrawCard = p2
oper.waitingServer = false
timerTick()
assert(#calls.outCard == beforeOut + 1, 'timer callback executes command')
local timerAck = Json.decode(files[ackPath])
assert(timerAck.state == 'submitted', 'timer ack ' .. tostring(timerAck.state))

-- 9. Retrying diagnostics keep the command pending and explain why.
oper.waitingServer = true
files[ackPath] = nil
files[cmdPath] = Json.encode({ id = 108, expire = os.time() + 10, action = 'discard',
  flag = 0x25, low = 0x25, tsumogiri = true, riichi = false })
UnityEngine.Time.realtimeSinceStartup = UnityEngine.Time.realtimeSinceStartup + 1
A.autoTick()
local retryAck = Json.decode(files[ackPath])
assert(retryAck.id == '108' and retryAck.state == 'retry' and retryAck.reason == 'not_ready',
  'retry ack id=' .. tostring(retryAck.id) .. ' state=' .. tostring(retryAck.state) .. ' reason=' .. tostring(retryAck.reason))
oper.waitingServer = false

-- 10. Visible action buttons expose projected top-edge coordinates.
Vector3 = { New = function(x, y, z) return { x = x, y = y, z = z } end }
local uiCam = {
  WorldToScreenPoint = function(self, pos) return { x = pos.x, y = pos.y, z = 1 } end
}
GameModules.UIMgr = { GetCamera = function() return uiCam end }
local activeBtn = {
  activeSelf = true,
  transform = {
    position = { x = 960, y = 540, z = 0 },
    rect = { height = 160 },
    lossyScale = { y = 1 },
    up = { x = 0, y = 1, z = 0 }
  }
}
local hiddenBtn = { activeSelf = false, transform = activeBtn.transform }
UIViewDef = { PlayerOper = 1 }
UIHelper = { FindView = function(def) return { operList = { hiddenBtn, activeBtn } } end }
UnityEngine.Time.realtimeSinceStartup = UnityEngine.Time.realtimeSinceStartup + 2
A.autoTick()
local withActions = Json.decode(files['/auto-test/riichi_auto_coords.json'])
assert(withActions.actions and #withActions.actions == 1, 'one visible action button')
local ab = withActions.actions[1]
assert(ab.idx == 2 and math.abs(ab.nx - 0.5) < 0.001 and math.abs(ab.ny - (1 - 620 / 1080)) < 0.002,
  'action button top coord ' .. tostring(ab.idx) .. ' ' .. tostring(ab.nx) .. ' ' .. tostring(ab.ny))


-- 11. Auto-next reads the configured stage and calls the game's startStage.
EModelType.Lobby = 'lobby'
EProceStateType = { Hall = 'hall', NormalRoom = 'normal_room' }
local startedStages = {}
local lobbyFake = {
  IsMatching = function() return false end,
  GetStageClassifies = function() return {
    { id = 41, playerCount = 4, stageType = 1, round = 1, isLock = false },
    { id = 42, playerCount = 4, stageType = 1, round = 2, isLock = false },
    { id = 43, playerCount = 3, stageType = 2, round = 2, isLock = false },
  } end,
  startStage = function(self, id) startedStages[#startedStages + 1] = id end,
  readStageClassifies = function() end,
}
local baseGetModel = GameModules.ModelMgr.GetModel
GameModules.ModelMgr.GetModel = function(self, kind)
  if kind == EModelType.Lobby then return lobbyFake end
  return baseGetModel(self, kind)
end
local currentProce = EProceStateType.Hall
GameModules.ProceMgr.GetCurrProceType = function() return currentProce end
files[cmdPath] = nil
local nextCfgPath = '/auto-test/riichi_auto_next.json'
local nextStatusPath = '/auto-test/riichi_auto_next_status.json'
files[nextCfgPath] = Json.encode({ enabled = true, players = 4, stage = 1, round = 2 })
UnityEngine.Time.realtimeSinceStartup = UnityEngine.Time.realtimeSinceStartup + 2
A.autoTick()
assert(#startedStages == 1 and startedStages[1] == 42,
  'auto-next starts configured stage ' .. tostring(startedStages[1]))
local st = Json.decode(files[nextStatusPath])
assert(type(st) == 'table' and string.find(st.text, '开始匹配', 1, true),
  'auto-next status ' .. tostring(st and st.text))

-- 12. Changing the choice picks the matching 3-player stage after cooldown.
files[nextCfgPath] = Json.encode({ enabled = true, players = 3, stage = 2, round = 2 })
UnityEngine.Time.realtimeSinceStartup = UnityEngine.Time.realtimeSinceStartup + 5
A.autoTick()
assert(#startedStages == 2 and startedStages[2] == 43,
  'auto-next picks 3p stage ' .. tostring(startedStages[2]))

-- 13. Auto-next confirms the game's single-round result view in NormalRoom.
currentProce = EProceStateType.NormalRoom
local clicked = 0
local shown = {}
UIHelper.IsViewShow = function(def) return shown[def] == true end
local singleView = { OnClickOkBtn = function(self) clicked = clicked + 1 end }
local baseFind = UIHelper.FindView
UIHelper.FindView = function(def)
  if def == 'GameResultSingle' then return singleView end
  return baseFind(def)
end
UIViewDef.GameResultSingle = 'GameResultSingle'
shown['GameResultSingle'] = true
UnityEngine.Time.realtimeSinceStartup = UnityEngine.Time.realtimeSinceStartup + 5
A.autoTick()
assert(clicked == 1, 'auto-next clicks single result ok ' .. tostring(clicked))

-- 14. Disabling the switch stops all hall/result input.
shown['GameResultSingle'] = false
currentProce = EProceStateType.Hall
files[nextCfgPath] = Json.encode({ enabled = false, players = 4, stage = 1, round = 2 })
UnityEngine.Time.realtimeSinceStartup = UnityEngine.Time.realtimeSinceStartup + 5
A.autoTick()
assert(#startedStages == 2, 'disabled auto-next must not start stages')
local off = Json.decode(files[nextStatusPath])
assert(type(off) == 'table' and string.find(off.text, '已关闭', 1, true),
  'auto-next off status ' .. tostring(off and off.text))


-- 15. A non-numeric classify id is forwarded unchanged instead of rejected.
files[nextCfgPath] = Json.encode({ enabled = true, players = 4, stage = 2, round = 1 })
lobbyFake.GetStageClassifies = function() return {
  { id = 'classify-77', playerCount = 4, stageType = 2, round = 1, isLock = false },
} end
UnityEngine.Time.realtimeSinceStartup = UnityEngine.Time.realtimeSinceStartup + 5
A.autoTick()
assert(startedStages[#startedStages] == 'classify-77',
  'non-numeric classify id ' .. tostring(startedStages[#startedStages]))

-- 16. extras bridge overrides display names for self and opponents without touching the network.
model.GetUserID = function() return 77 end
CommonHelper = { GetPlayerNickName = function(live_type, uid, origin) return origin end }
local extrasPath = '/auto-test/riichi_auto_extras.json'
files[extrasPath] = Json.encode({ selfName = 'MeName', opponentMode = 'preset',
  opponentNames = {'', '', ''} })
UnityEngine.Time.realtimeSinceStartup = UnityEngine.Time.realtimeSinceStartup + 5
A.autoTick()
assert(CommonHelper.GetPlayerNickName(0, 77, 'Orig', 0, 0) == 'MeName', 'self display name')
A.extras.slots['88'] = 1
assert(CommonHelper.GetPlayerNickName(0, 88, 'Opp', 0, 0) == '领头的羊', 'preset opponent name')
A.extras.count = 3
A.extras.slots['89'] = 3
assert(CommonHelper.GetPlayerNickName(0, 89, 'Opp', 0, 1) == '镇山的虎', 'CPU/3p preset opponent name')
UnityEngine.Time.realtimeSinceStartup = UnityEngine.Time.realtimeSinceStartup + 2
A.autoTick()
local state = Json.decode(files['/auto-test/riichi_auto_state.json'] or '{}')
assert(type(state) == 'table' and state.safe == true, 'state file reports safe lobby')

print('Lua unattended adapter checks passed: 19')
