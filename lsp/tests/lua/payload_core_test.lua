-- Offline sanity test for the injected Lua payload (LuaJ 3.0.1, mirrors the
-- game's scripting surface that the local-cosmetics core touches during
-- install, request/response rewriting, and room/settlement hooks).
local PAYLOAD = assert(arg[1], 'payload path required')

local function deepcopy(v)
  if type(v) ~= 'table' then return v end
  local o = {}
  for k, x in pairs(v) do o[k] = deepcopy(x) end
  return o
end

local prefs, encoded = {}, {}
local token = 0
Json = {
  encode = function(v)
    token = token + 1
    local k = 'fixture-' .. token
    encoded[k] = deepcopy(v)
    return k
  end,
  decode = function(k)
    assert(encoded[k], 'invalid fixture json')
    return deepcopy(encoded[k])
  end
}
csharp = { PlayerPrefs = {
  GetString = function(k, d) local v = prefs[k]; if v == nil then return d end; return v end,
  SetString = function(k, v) prefs[k] = v end,
  Save = function() end
} }
EModelType = { Player = 'player' }
local uidValue = 111
local nativeModel = { GetUserID = function() return uidValue end }
GameModules = { ModelMgr = { GetModel = function() return nativeModel end } }
Configuration = {
  role_config = { [10001] = { id = 10001, source = 1 }, [10069] = { id = 10069, source = 2 }, [20004] = { id = 20004, source = 0 } },
  role_skin_config = { [1000101] = { role_id = 10001 }, [1006902] = { role_id = 10069 } },
  item_config = { [10002] = { id = 10002, type = 10 }, [14001] = { id = 14001, type = 14 }, [14002] = { id = 14002, type = 14 }, [30001] = { id = 30001, type = 30 } },
  title_config = { [10101] = { id = 10101 }, [10201] = { id = 10201 } },
}

local A = assert(loadfile(PAYLOAD))()

-- 1. Catalogue unlocks keep progression fields intact.
local r = { code = 0, data = { roleList = { { roleID = 10001, isOwn = false, FeelValue = 19 } }, useRoleID = 10001 } }
A.read('users/getRoleInfo', {}, r)
assert(r.data.roleList[1].isOwn and #r.data.roleList == 2, 'playable roles exposed locally')
assert(r.data.roleList[1].FeelValue == 19, 'progression preserved')

local skins = { code = 0, data = { { skinID = 1006902, isOwn = false } } }
A.read('users/getSkinInfo', { roleID = 10069 }, skins)
assert(skins.data[1].isOwn and skins.data[1].ownemoticon, 'skins exposed locally')

local bag = { code = 0, data = { { itemID = 10002, itemType = 10, num = 7 } } }
A.read('backpack/userItemList', {}, bag)
assert(bag.data[1].num == 7 and #bag.data == 4, 'only cosmetic inventory extended')

-- 2. Local selection stays local: no request reaches the real network.
local calls = 0
local http = { MjGamePost = function(url, data, cb, params) calls = calls + 1; if cb then cb({ code = 0, data = {} }, params) end end }
A.install(http)
local ok
http.MjGamePost('users/updateRoleInfo', { roleID = 10069, skinID = 1006902, model = 0 },
  function(ret) ok = ret.code == 0 end, {})
assert(ok and calls == 0, 'local selection never sent to server')

-- 3. Room packets get the local role/skin for this user only.
local me = { user = { user_id = 111, role_id = 10001, skin_id = 1000101 }, hand_cards = { 1, 2, 3 }, hand_chips = 25000 }
local other = { user = { user_id = 222, role_id = 10001, skin_id = 1000101 } }
A.onMessage({ cmd = 'cmd_enter_room', data = { players = { me, other } } })
assert(me.user.role_id == 10069 and me.user.skin_id == 1006902, 'own table profile overridden')
assert(other.user.role_id == 10001 and me.hand_chips == 25000 and me.hand_cards[1] == 1, 'others and gameplay untouched')

-- 4. Selection persists across restart and is isolated per account.
A.states = {}
local restored = { code = 0, data = { roleList = { { roleID = 10069, isOwn = false } } } }
A.read('users/getRoleInfo', {}, restored)
assert(restored.data.useRoleID == 10069, 'selection survives restart')
uidValue = 333
local separate = { code = 0, data = { roleList = { { roleID = 10001, isOwn = false } }, useRoleID = 10001 } }
A.read('users/getRoleInfo', {}, separate)
assert(separate.data.useRoleID == 10001, 'accounts are isolated')
uidValue = 111

-- 5. Cosmetic equip & friend room overlay
A.write('backpack/equipItem', { itemID = 14002 })
A.write('users/updateTitle', { titleID = 10201, isSync = true })
local room = { cmd = 'cmd_enter_room', data = { players = { me, other } } }
A.onMessage(room)
assert(me.user.card_back_id == 14002 and me.user.title_id == 10201, 'cosmetic equip and title applied')

print('LSP payload checks passed: 5')
