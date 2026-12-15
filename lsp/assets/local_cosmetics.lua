-- AkagiPlus independent local cosmetics. No changes to purchases or account entitlements.
-- Runs after the client's own HTTP decoding, and changes only local cosmetic views.
if _G.AkagiPlusLocalCosmetics then return _G.AkagiPlusLocalCosmetics end
local A = {version = 14, states = {}, headModes = {}}
local cosmeticTypes = {[13]=true,[14]=true,[15]=true,[16]=true,[17]=true,[18]=true,[19]=true,[20]=true,[22]=true,[24]=true,[25]=true,[26]=true,[27]=true,[28]=true,[30]=true,[36]=true,[37]=true,[38]=true,[39]=true,[40]=true,[42]=true}
local wireTypes = {[13]='riichi_stick_id',[14]='card_back_id',[15]='tablecloth_id',[16]='special_effect_id',[17]='riichi_effect_id',[19]='match_music_id',[20]='riichi_music_id',[24]='ming_effect_id',[26]='card_face_id',[30]='profile_frame_id',[36]='table_frame_id',[37]='head_id',[39]='hand_id'}
local function copy(v)
    if type(v) ~= 'table' then return v end
    local out = {}; for k,x in pairs(v) do out[k] = copy(x) end; return out
end
local function uid()
    local ok,v = pcall(function() return GameModules.ModelMgr:GetModel(EModelType.Player):GetUserID() end)
    if ok and v and tonumber(v) and tonumber(v) > 0 then return tostring(v) end
end
local function codec() return Json or json end
local function state()
    local id = uid(); if not id then return nil end
    if not A.states[id] then
        local s = {}; local raw = csharp.PlayerPrefs.GetString('AkagiPlus.LocalCosmetics.v1.'..id, '')
        if raw ~= '' then local ok,v=pcall(codec().decode,raw); if ok and type(v)=='table' and v.version==1 then s=v end end
        s.version=1;s.home=nil -- Older builds cached an entire response that was never read.
        for _,name in ipairs({'skins','equips','pages','stars','suits','suitOrder','deletedSuits','game'}) do
            if type(s[name])~='table' then s[name]={} end
        end
        A.states[id]=s
    end
    return A.states[id]
end
local function save(s)
    local id=uid(); assert(id,'No active local account')
    csharp.PlayerPrefs.SetString('AkagiPlus.LocalCosmetics.v1.'..id,codec().encode(s)); csharp.PlayerPrefs.Save()
end
local function config(name) return (Configuration and Configuration[name]) or {} end
-- The client's class table exposes its constructor, while methods live on instances.
local voicePreviewClass
local function watchVoicePreview()
    local def = UISubViewDef and UISubViewDef.RoleSound
    if voicePreviewClass or not def or def.viewName ~= 'RoleNewSoundView' then return end
    local ok, view = pcall(require, def.viewPath..'/'..(def.viewScriptName or def.viewName))
    if not ok or type(view) ~= 'table' or type(view.new) ~= 'function' then return end
    local create = view.new
    view.new = function(...)
        local child = create(...)
        local isUnlock = child.IsUnlock
        if type(isUnlock) ~= 'function' then return child end
        child.IsUnlock = function(self, data)
            local id = tonumber(data.id)
            if data.unlock == 3 and id and id >= 6002 and id <= 6008 and id % 1 == 0 then
                return true
            end
            return isUnlock(self, data)
        end
        return child
    end
    voicePreviewClass = view
end

-- Keep genuine progression and holiday ownership in the account data.
local previewCatalog
local function unlockVoicePreviews()
    local kinds=EnumDefine and EnumDefine.RoleSoundUnlockType
    if not kinds then return end
    local sounds=config('role_sound_config')
    if sounds==previewCatalog then return end
    for _,v in pairs(sounds) do
        if type(v)=='table' and v.unlock==kinds.Awake then v.unlock=kinds.Default end
    end
    previewCatalog=sounds
end
local function setMatch(s,r)
    s.match=copy(r);s.game.roles={copy(r)};s.game.isRoleRandom=false
end
local function validRole(id) return type(id)=='number' and config('role_config')[id] ~= nil end
local function validSkin(role,skin)
    if not validRole(role) then return false end
    if skin==0 then return true end
    local c=config('role_skin_config')[skin]; return c and c.role_id==role
end
local function overlayRole(v,r,style)
    if not r then return end
    if style=='wire' then v.role_id=r.roleID;v.skin_id=r.skinID;v.model=r.model or 0
    elseif style=='friend' then v.roleId=r.roleID;v.skinId=r.skinID;v.model=r.model or 0
    else v.roleID=r.roleID;v.skinID=r.skinID;v.model=r.model or 0 end
end
local function ownList(list,field)
    if type(list)~='table' then return end
    for _,v in ipairs(list) do if type(v)=='table' then v.isOwn=true; if field then v[field]=true end end end
end
local function exposeRuYueLiShaSkin(list, roleId)
    local skinId = 1003502
    if roleId ~= 10035 or type(list) ~= 'table' or not validSkin(roleId,skinId) then return end
    for _, skin in ipairs(list) do
        if skin.skinID == skinId then return end
    end
    local definition = config('role_skin_config')[skinId]
    list[#list+1] = {skinID=skinId, roleID=roleId, source=definition.source, isOwn=true, ownemoticon=true}
end
local function roleList(list,s)
    if type(list)~='table' then return end
    local seen={}; for _,v in ipairs(list) do v.isOwn=true;seen[v.roleID]=true; if s.stars[tostring(v.roleID)]~=nil then v.isStar=s.stars[tostring(v.roleID)];v.starTime=v.isStar and (s.starTime or 1) or 0 end; if s.skins[tostring(v.roleID)] then v.recentSkinId=s.skins[tostring(v.roleID)].skinID end end
    local template=list[1]
    if not template then return end
    for id,c in pairs(config('role_config')) do
        if type(id)=='number' and id>=10000 and id<20000 and c.source and c.source>0 and not seen[id] then
            local v=copy(template);v.roleID=id;v.isOwn=true;v.isCanGet=true;v.FeelValue=0;v.oathValue=0;v.cultivateStatus=0;v.recentSkinId=0;v.model=0;v.isStar=s.stars[tostring(id)] or false;v.starTime=v.isStar and (s.starTime or 1) or 0;v.priority=0;list[#list+1]=v
        end
    end
end
local function inventory(list,req,onlyFrames)
    if type(list)~='table' then return end
    local seen={}; for _,v in ipairs(list) do
        seen[v.itemID]=true
        local c=config('item_config')[v.itemID]
        if c and cosmeticTypes[c.type] then v.num=math.max(tonumber(v.num) or 0,1);v.isOwn=true;v.expiredAt=0;v.limitedEndTime=0;v.isExpired=false end
    end
    local requested
    if req.itemsID then requested={};for _,id in ipairs(req.itemsID) do requested[id]=true end end
    for id,c in pairs(config('item_config')) do
        local allowed=cosmeticTypes[c.type] and (not onlyFrames or c.type==30)
        if allowed and not seen[id] and (not req.itemType or req.itemType==c.type) and (not requested or requested[id]) then
            list[#list+1]={itemID=id,itemType=c.type,num=1,label=0,expiredAt=0,limitedEndTime=0,isExpired=false,isNew=false}
        end
    end
end
local function applyEquips(list,s)
    if type(list)~='table' then return end
    for ty,eq in pairs(s.equips) do
        local found=false
        for i,v in ipairs(list) do if v.ItemType==tonumber(ty) then list[i]=copy(eq);found=true;break end end
        if not found then list[#list+1]=copy(eq) end
    end
end
local function pagesList(s)
    local list={};for _,p in pairs(s.pages) do list[#list+1]=copy(p) end;table.sort(list,function(a,b)return tostring(a.id)<tostring(b.id)end);return list
end

local function hallRole(s)
    local p=s.pages[tostring(s.activePage)]
    return p and {roleID=p.roleID,skinID=p.skinID,model=p.model or 0} or s.match
end
local function rememberWear(s,r,selectForMatch)
    s.skins[tostring(r.roleID)]=copy(r)
    local p=s.pages[tostring(s.activePage)]
    local changesHall=p and p.roleID==r.roleID
    if changesHall then p.skinID=r.skinID;p.model=r.model or 0 end
    if selectForMatch or (s.match and s.match.roleID==r.roleID) or (changesHall and s.syncInGame==true) then setMatch(s,r) end
end
local function migrateSkinSync(s)
    if s.skinSyncVersion==1 then return end
    local p=s.pages[tostring(s.activePage)]
    local role=(s.syncInGame==true and p) or s.match
    if role and validSkin(role.roleID,role.skinID or 0) then
        local r={roleID=role.roleID,skinID=role.skinID or 0,model=role.model or 0}
        -- The active hall plan is authoritative when hall/game synchronization is on.
        -- With independent roles, retain the match role and its latest worn skin.
        if s.syncInGame~=true then
            local worn=s.skins[tostring(r.roleID)]
            if worn and validSkin(worn.roleID,worn.skinID) then r=copy(worn) end
        end
        setMatch(s,r)
    end
    s.skinSyncVersion=1
end
local function isRoleHead(id)
    return id==0 or (type(id)=='number' and id>=100000000 and id<200000000 and validRole(math.floor(id/10000)))
end
local function encodedHead(role)
    if not role or not validSkin(role.roleID,role.skinID or 0) then return nil end
    return role.roleID*10000+((role.skinID or 0)%100)*100+(role.model or 0)
end
local function followsHead(s,id)
    if s.followHallHead~=nil then return s.followHallHead end
    return isRoleHead(id)
end
local function currentHead(s,fallback)
    local id=s.headID
    if id==nil then id=fallback end
    return followsHead(s,id) and (encodedHead(hallRole(s)) or id) or id
end
local function selectHead(s,id)
    s.headID=id
    local mode=A.headModes[tostring(id)]
    if mode~=nil then s.followHallHead=mode else s.followHallHead=isRoleHead(id) end
end

-- These are the client's distinct cosmetic endpoints, not aliases of home-page saves.
local function profile(v,s,style,role)
    overlayRole(v,role or s.match,style)
    local head=currentHead(s,style=='wire' and v.head_id or v.headID)
    local title=(style and s.game.titleIDs and s.game.titleIDs[1]) or s.titleID
    local frame=(style and s.game.profileFrames and s.game.profileFrames[1]) or (s.equips['30'] or {}).ItemID
    if style=='wire' then
        if title~=nil then v.title_id=title end
        if frame~=nil then v.profile_frame_id=frame end
        for ty,eq in pairs(s.equips) do local field=wireTypes[tonumber(ty)];if field then v[field]=eq.ItemID end end
        if head~=nil then v.head_id=head end
    else
        if head~=nil then v.headID=head end
        if title~=nil then v.titleID=title end
        if frame~=nil then v.profileFrameID=frame end
    end
end
local function selfFriend(v,s)
    if type(v)=='table' and tostring(v.userID)==uid() then profile(v,s,'friend') end
end
local function listStates(list,field,selected,idField)
    for _,v in ipairs(list or {}) do
        v[field]=(selected~=nil and v[idField]==selected) and 2 or ((selected==nil and v[field]==2) and 2 or 1)
        v.expiredAt=0
    end
end
local function avatarList(list,s)
    local role=hallRole(s)
    local selected=s.headID
    if selected==nil then
        for _,v in ipairs(list or {}) do if v.headState==2 then selected=v.headID;break end end
    end
    for _,v in ipairs(list or {}) do
        local original=v.headID
        local dynamic=isRoleHead(original) and (v.type==nil or v.type==1)
        A.headModes[tostring(original)]=dynamic
        if dynamic then
            overlayRole(v,role)
            v.headID=encodedHead(role) or original
            A.headModes[tostring(v.headID)]=true
        end
    end
    listStates(list,'headState',currentHead(s,selected),'headID')
end
local function syncAvatar(s)
    local ok,player=pcall(function()return GameModules.ModelMgr:GetModel(EModelType.Player)end)
    if not ok or not player then return end
    local head=currentHead(s,player.userHeadId)
    if head==nil then return end
    local changed=player.userHeadId~=head
    player.userHeadId=head
    if player.home_user_data then player.home_user_data.headID=head end
    if player.my_user_base_data then player.my_user_base_data.headID=head end
    for _,group in pairs(player.user_base_datas or {}) do
        for _,v in pairs(group) do v.headID=head end
    end
    -- Cached avatar rows may already be on screen when the hall role changes.
    for _,v in ipairs(player.custom_head_list_data or {}) do
        if A.headModes[tostring(v.headID)]==true then
            overlayRole(v,hallRole(s));v.headID=encodedHead(hallRole(s)) or v.headID
            A.headModes[tostring(v.headID)]=true
        end
        v.headState=v.headID==head and 2 or 1
    end
    if changed and Event and Event.Brocast and NetEvt then
        if player.home_user_data and NetEvt.homeUserData then pcall(Event.Brocast,NetEvt.homeUserData,player.home_user_data,{}) end
        if player.my_user_base_data and NetEvt.userBaseData then pcall(Event.Brocast,NetEvt.userBaseData,player.my_user_base_data,{}) end
    end
end
local function applyGame(d,s)
    for k,v in pairs(s.game) do d[k]=copy(v) end
    if s.match then d.roles={copy(s.match)};d.isRoleRandom=false end
end
local function rememberSuit(s,p,tab)
    local id=tostring(p.id)
    if not s.suits[id] then s.suitOrder[#s.suitOrder+1]=p.id end
    p=copy(p);p.tab=p.tab or tab;s.suits[id]=p
end
local function suitList(s,tab)
    local list={}
    for _,id in ipairs(s.suitOrder) do
        local p=s.suits[tostring(id)]
        if p and not s.deletedSuits[tostring(id)] and (tab==nil or p.tab==nil or p.tab==tab) then
            local v=copy(p);v.usable=true;list[#list+1]=v
        end
    end
    return list
end
local function validateItems(items)
    assert(type(items)=='table','Missing local suit items')
    for _,v in ipairs(items) do
        if v.Category==1 then
            assert(validSkin(v.ItemType,v.ItemID),'Invalid suit role/skin')
            for _,r in ipairs(v.RandSkinItems or {}) do assert(validSkin(r.roleId,r.skinId),'Invalid role pool') end
        elseif v.Category==4 then
            assert(v.ItemID==0 or config('title_config')[v.ItemID],'Invalid suit title')
        elseif v.Category==5 then
            assert(isRoleHead(v.ItemID) or config('item_config')[v.ItemID],'Invalid suit head')
        else
            local c=config('item_config')[v.ItemID]
            assert(c and cosmeticTypes[c.type] and c.type==v.ItemType,'Invalid suit cosmetic')
            for _,id in ipairs(v.RandItemIDs or {}) do assert(config('item_config')[id] and config('item_config')[id].type==c.type,'Invalid suit pool') end
        end
    end
end
local function useSuit(s,items)
    validateItems(items)
    for _,v in ipairs(items) do
        if v.Category==1 then
            local r={roleID=v.ItemType,skinID=v.ItemID,model=v.Model or 0}
            setMatch(s,r);s.skins[tostring(r.roleID)]=copy(r)
            if v.headID~=nil then selectHead(s,v.headID) end
        elseif v.Category==4 then s.game.titleIDs={v.ItemID};s.game.isTitleRandom=false
        elseif v.Category==5 then selectHead(s,v.ItemID)
        else
            s.equips[tostring(v.ItemType)]={ItemType=v.ItemType,ItemID=v.ItemID,IsRand=v.IsRand or false,RandItemIDs=copy(v.RandItemIDs or {v.ItemID}),Model=v.Model or 0}
            if v.ItemType==30 then s.game.profileFrames={v.ItemID};s.game.isProfileFramesRandom=false end
        end
    end
end

function A.read(url,req,ret)
    if type(ret)~='table' or ret.code~=0 then return ret end
    local s=state();if not s then return ret end
    migrateSkinSync(s)
    local d=ret.data;req=req or {}
    if url=='users/getRoleInfo' or url=='users/getRoleAndSkin' or url=='users/getRoleVoices' then unlockVoicePreviews() end
    if url=='users/getRoleInfo' and type(d)=='table' then
        roleList(d.roleList,s)
        if s.match then d.useRoleID=s.match.roleID;d.useSkinID=s.match.skinID;d.model=s.match.model or 0 end
    elseif url=='users/getSkinInfo' then
        ownList(d,'ownemoticon');exposeRuYueLiShaSkin(d,req.roleID)
    elseif url=='users/getRoleAndSkin' and type(d)=='table' then
        roleList(d.roleList,s);ownList(d.skinList,'ownemoticon')
        exposeRuYueLiShaSkin(d.skinList,req.roleID)
        if d.roleInfo then d.roleInfo.isOwn=true end
    elseif url=='users/getAllSkinInfo' then ownList(d)
    elseif url=='users/userBaseData' and tostring(req.userID)==uid() and type(d)=='table' then profile(d,s)
    elseif url=='users/homeUserData' and type(d)=='table' then
        profile(d,s,nil,hallRole(s))
    elseif url=='users/getHeadList' then avatarList(d,s)
    elseif url=='lobbys/enterFriendMatch' or url=='lobbys/getFriendMatchInfo' or url=='lobbys/createFriendMatch' then
        if type(d)=='table' then for _,v in ipairs(d.players or {}) do selfFriend(v,s) end end
    elseif url=='backpack/userEquipSuitV2' and type(d)=='table' then
        for _,v in ipairs(d.list or {}) do if not s.suits[tostring(v.id)] and not s.deletedSuits[tostring(v.id)] then rememberSuit(s,v,req.tab) end end
        d.list=suitList(s,req.tab);d.total=#suitList(s);save(s)
    elseif url=='backpack/suitSkins' then
        local seen={};ret.list=ret.list or {}
        for _,v in ipairs(ret.list) do seen[tostring(v.roleId)..':'..tostring(v.skinId)..':'..tostring(v.model or 0)]=true;if s.stars[tostring(v.roleId)]~=nil then v.favor=s.stars[tostring(v.roleId)] end end
        for id,c in pairs(config('role_skin_config')) do
            local role=c.role_id;local rc=config('role_config')[role]
            if rc and role>=10000 and role<20000 and rc.source and rc.source>0 then
                local k=tostring(role)..':'..tostring(id)..':0'
                if not seen[k] then ret.list[#ret.list+1]={roleId=role,skinId=id,model=0,favor=s.stars[tostring(role)] or false} end
            end
        end
    elseif url=='backpack/userItemList' then inventory(d,req,false)
    elseif url=='backpack/userProfileFrame' then inventory(d,req,true)
    elseif url=='users/getTitleList' then
        listStates(d,'titleState',s.titleID,'titleID')
    elseif url=='backpack/userEquip' then applyEquips(d,s)
    elseif url=='users/homePageList' and type(d)=='table' then
        for _,p in ipairs(d.list or {}) do if not s.pages[tostring(p.id)] then s.pages[tostring(p.id)]=copy(p) end end
        d.list=pagesList(s);if s.activePage then d.useHomePageId=s.activePage end
        if s.syncInGame~=nil then d.syncInGame=s.syncInGame else s.syncInGame=d.syncInGame end
        if s.enterRand~=nil then d.enterRand=s.enterRand end
    elseif url=='users/userHomePage' and type(d)=='table' and type(d.homePage)=='table' then
        local original=d.homePage;local id=s.activePage or original.id
        if not s.pages[tostring(original.id)] then s.pages[tostring(original.id)]=copy(original) end
        d.homePage=copy(s.pages[tostring(id)] or original);s.activePage=d.homePage.id
        if type(d.gamePage)=='table' then applyGame(d.gamePage,s) end
        save(s)
    end
    syncAvatar(s)
    return ret
end
local setters={}
for _,url in ipairs({
    'users/updateRoleInfo','users/roleWearSkin','users/changeRoleModel','users/addRoleStar',
    'users/updateHead','users/updateTitle','users/editUserSyncSwitch',
    'users/editHomePage','users/addHomePage','users/removeHomePage','users/useHomePage','users/editUserHomePage',
    'backpack/equipItem','backpack/batchItemEquip','backpack/unloadEquip','backpack/updateGameSuit',
    'backpack/addEquipSuitV1','backpack/editEquipSuitV1','backpack/useEquipSuitV1','backpack/removeEquipSuit','backpack/equipSuitSort',
}) do setters[url]=true end
function A.write(url,req)
    if not setters[url] then return nil end
    local s=state();if not s then return nil end
    migrateSkinSync(s)
    req=req or {};local result={code=0,message='ok',data={}}
    if url=='users/addRoleStar' then
        assert(validRole(req.roleID),'Unknown local star role');s.stars[tostring(req.roleID)]=req.isSet==true;s.starTime=os.time()
    elseif url=='users/updateHead' then
        assert(type(req.headID)=='number','Missing local head');selectHead(s,req.headID);result.data=true;result.HeadID=currentHead(s)
    elseif url=='users/updateTitle' then
        assert(req.titleID==0 or config('title_config')[req.titleID],'Unknown local title');s.titleID=req.titleID
        if req.isSync then s.game.titleIDs={req.titleID};s.game.isTitleRandom=false end
    elseif url=='users/editUserSyncSwitch' then
        s.game.isSyncProfileFrame=req.syncProfileFrame;s.game.isSyncTitle=req.syncTitle
    elseif url=='backpack/updateGameSuit' then
        if req.category==4 then
            assert(req.titleId==0 or config('title_config')[req.titleId],'Unknown local title');s.game.titleIDs={req.titleId};s.game.isTitleRandom=false
            if req.isSync then s.titleID=req.titleId end
        else
            assert(config('item_config')[req.profileFrameId] and config('item_config')[req.profileFrameId].type==30,'Unknown frame')
            s.game.profileFrames={req.profileFrameId};s.game.isProfileFramesRandom=false
            if req.isSync then s.equips['30']={ItemType=30,ItemID=req.profileFrameId,RandItemIDs={req.profileFrameId}} end
        end
    elseif url=='backpack/addEquipSuitV1' then
        local id='ap-suit-'..tostring(os.time())..'-'..tostring(#s.suitOrder+1)
        local p={id=id,name=req.name,tab=req.tab,usable=true,items={},createTime=os.time()}
        rememberSuit(s,p,req.tab);result.data=copy(p)
    elseif url=='backpack/editEquipSuitV1' or url=='backpack/useEquipSuitV1' then
        validateItems(req.items)
        local p=copy(s.suits[tostring(req.id)] or {id=req.id});assert(p.id,'Missing local suit id')
        p.name=req.name;p.items=copy(req.items);p.usable=true;rememberSuit(s,p,p.tab);result.data=copy(p)
        if url=='backpack/useEquipSuitV1' then
            useSuit(s,req.items);local usable={};for id in pairs(s.suits) do usable[id]=true end;result.data={useable=usable}
        end
    elseif url=='backpack/removeEquipSuit' then s.suits[tostring(req.id)]=nil;s.deletedSuits[tostring(req.id)]=true
    elseif url=='backpack/equipSuitSort' then s.suitOrder=copy(req.suitIds or s.suitOrder)
    elseif url=='users/updateRoleInfo' or url=='users/roleWearSkin' or url=='users/changeRoleModel' then
        local role=req.roleID;local previous=s.skins[tostring(role)] or {}
        local skin=req.skinID or previous.skinID or 0
        assert(validSkin(role,skin),'Unknown local role or skin')
        local model=req.model;if model==nil then model=previous.model or 0 end
        rememberWear(s,{roleID=role,skinID=skin,model=model},url=='users/updateRoleInfo')
    elseif url=='backpack/equipItem' or url=='backpack/batchItemEquip' or url=='backpack/unloadEquip' then
        local id=req.itemID or (req.itemIDs or {})[1];local c=config('item_config')[id]
        if not c or not cosmeticTypes[c.type] then return nil end
        local ids=copy(req.itemIDs or {id})
        for _,x in ipairs(ids) do assert(config('item_config')[x] and config('item_config')[x].type==c.type,'Invalid local equip list') end
        if url=='backpack/unloadEquip' or req.isEquip==false then s.equips[tostring(c.type)]=nil
        else s.equips[tostring(c.type)]={ItemType=c.type,ItemID=id,RandItemIDs=ids,IsRand=false} end
        if c.type==30 and req.isSync then s.game.profileFrames={id};s.game.isProfileFramesRandom=false end
    elseif url=='users/editHomePage' or url=='users/addHomePage' then
        local p=copy(req.homePage);assert(type(p)=='table','Unsupported home-page schema')
        if url=='users/addHomePage' then p.id='ap-local-'..tostring(os.time())..'-'..tostring(#pagesList(s)+1);result.data=copy(p) end
        assert(p.id,'Missing local page id');s.pages[tostring(p.id)]=p
        if p.id==s.activePage and validSkin(p.roleID,p.skinID or 0) then s.skins[tostring(p.roleID)]={roleID=p.roleID,skinID=p.skinID or 0,model=p.model or 0} end
        if s.syncInGame==true and validSkin(p.roleID,p.skinID or 0) then setMatch(s,{roleID=p.roleID,skinID=p.skinID or 0,model=p.model or 0}) end
    elseif url=='users/removeHomePage' then s.pages[tostring(req.homePageId)]=nil
    elseif url=='users/useHomePage' then assert(s.pages[tostring(req.homePageId)],'Unknown local page');s.activePage=req.homePageId
        local p=s.pages[tostring(req.homePageId)];if validSkin(p.roleID,p.skinID or 0) then s.skins[tostring(p.roleID)]={roleID=p.roleID,skinID=p.skinID or 0,model=p.model or 0} end;if s.syncInGame==true and validSkin(p.roleID,p.skinID or 0) then setMatch(s,{roleID=p.roleID,skinID=p.skinID or 0,model=p.model or 0}) end
    elseif url=='users/editUserHomePage' then
        s.syncInGame=req.syncInGame;s.enterRand=req.enterRand
        local p=s.pages[tostring(s.activePage)]
        if s.syncInGame==true and p and validSkin(p.roleID,p.skinID or 0) then setMatch(s,{roleID=p.roleID,skinID=p.skinID or 0,model=p.model or 0}) end
    end
    save(s);syncAvatar(s);return result
end
local function settlementAppearance(data)
    local s = state()
    if not s then return end
    migrateSkinSync(s)
    local role = s.match or s.skins[tostring(data.roleId)]
    if role and validSkin(role.roleID,role.skinID) then return role end
end

local settlementView
local function installSettlementPortrait()
    if settlementView then return end
    local def = UIViewDef and UIViewDef.FavorabilitySettlement
    if not def then return end
    local ok, view = pcall(require, def.viewPath..'/'..def.viewName)
    if not ok or type(view) ~= 'table' or type(view.new) ~= 'function' then return end
    local create = view.new
    view.new = function(...)
        local instance = create(...)
        local refresh = instance.RefershView
        if type(refresh) ~= 'function' then return instance end
        instance.RefershView = function(self)
            local data = self.favorabilityData
            local role = settlementAppearance(data)
            if not role then return refresh(self) end

            -- The native refresh loads its portrait synchronously before rendering progress.
            -- Match its original arguments instead of comparing Unity object wrappers.
            local load = UIHelper.LoadRoleImg
            UIHelper.LoadRoleImg = function(roleId,skinId,model,loader,target,panel,...)
                if panel == EnumDefine.ShowRolePanel.UpStage
                    and roleId == data.roleId and skinId == data.skinId and model == data.model then
                    UIHelper.LoadRoleImg = load
                    return load(role.roleID,role.skinID,role.model or 0,loader,target,panel,...)
                end
                return load(roleId,skinId,model,loader,target,panel,...)
            end
            local ok,err = pcall(refresh,self)
            UIHelper.LoadRoleImg = load
            if not ok then error(err,0) end
        end
        local showVoiceBubble = instance.SetViewGoShow
        if type(showVoiceBubble) == 'function' then
            instance.SetViewGoShow = function(self, viewState)
                local data = self.favorabilityData
                local role = settlementAppearance(data)
                if not role then return showVoiceBubble(self, viewState) end

                -- The native bubble derives both audio and subtitle from these fields.
                -- Keep the account's settlement data for the rest of the view.
                local presentation = setmetatable({
                    roleId=role.roleID, skinId=role.skinID, model=role.model or 0,
                }, {__index=data})
                self.favorabilityData = presentation
                local ok, err = pcall(showVoiceBubble, self, viewState)
                self.favorabilityData = data
                if not ok then error(err, 0) end
            end
        end
        return instance
    end
    settlementView = view
end

local settlementUI
local function watchCosmeticViews()
    watchVoicePreview()
    if settlementUI or not UIHelper or type(UIHelper.ShowView) ~= 'function' then return end
    local show = UIHelper.ShowView
    UIHelper.ShowView = function(def,...)
        watchVoicePreview()
        if UIViewDef and def == UIViewDef.FavorabilitySettlement then
            installSettlementPortrait()
        end
        return show(def,...)
    end
    settlementUI = UIHelper
end

function A.onMessage(packet)
    watchCosmeticViews()
    if type(packet)~='table' or type(packet.data)~='table' then return end
    if packet.cmd=='cmd_feel_value_settle' then
        installSettlementPortrait()
        return
    end
    if packet.cmd~='cmd_enter_room' and packet.cmd~='cmd_friend_match_action' then return end
    local s=state();if not s then return end
    migrateSkinSync(s)
    local d=packet.data
    if packet.cmd=='cmd_enter_room' then
        for _,p in ipairs(d.players or {}) do
            local u=p.user
            if u and tostring(u.user_id)==uid() then profile(u,s,'wire') end
        end
    else
        selfFriend(d.player,s)
        for _,v in ipairs(d.players or {}) do selfFriend(v,s) end
    end
end
function A.install(http)
    if http.__akagiplus_local then return end
    http.__akagiplus_local=true;local original=http.MjGamePost
    http.MjGamePost=function(url,data,callback,params,...)
        watchCosmeticViews()
        if setters[url] then
            local ok,response=pcall(A.write,url,data)
            if not ok then response={code=1,message='AkagiPlus local cosmetic selection failed',data={}} end
            if response then if callback then callback(response,params) end;return end
        end
        if not callback then return original(url,data,callback,params,...) end
        return original(url,data,function(ret,...)
            local ok,v=pcall(A.read,url,data,ret)
            if not ok then if logWarn then logWarn('[AkagiPlus LocalCosmetics] read schema not supported') end;v=ret end
            return callback(v,...)
        end,params,...)
    end
    if logWarn then logWarn('[AkagiPlus LocalCosmetics] installed v'..A.version) end
end

-- ----------------------------------------------------------- unattended bridge
-- Java owns model policy/timing and writes one data command file. This adapter
-- only validates it against the live game state and calls the game's own normal
-- discard/operation methods on the Unity main thread. No code is eval'd.
local Auto = { lastId = 0, ready = false, actions = nil, lastTick = -1 }
A.auto = Auto
local function autoPaths()
    local base = nil
    local ok, value = pcall(function() return csharp.Application.persistentDataPath end)
    if ok and type(value) == 'string' and value ~= '' then base = value end
    if not base then
        local ok2, value2 = pcall(function() return Application.persistentDataPath end)
        if ok2 and type(value2) == 'string' and value2 ~= '' then base = value2 end
    end
    if not base then
        local ok3, value3 = pcall(function() return UnityEngine.Application.persistentDataPath end)
        if ok3 and type(value3) == 'string' and value3 ~= '' then base = value3 end
    end
    if not base then return nil end
    return base .. '/riichi_auto_cmd.json', base .. '/riichi_auto_ack.json',
            base .. '/riichi_auto_coords.json', base .. '/riichi_auto_next.json',
            base .. '/riichi_auto_next_status.json', base .. '/riichi_auto_extras.json',
            base .. '/riichi_auto_state.json'
end
local function autoRead(path)
    local ok, value = pcall(function() return csharp.System.IO.File.ReadAllText(path) end)
    if ok and type(value) == 'string' then return value end
    local sys = rawget(_G, 'System')
    if sys and sys.IO and sys.IO.File then
        local ok2, value2 = pcall(function() return sys.IO.File.ReadAllText(path) end)
        if ok2 and type(value2) == 'string' then return value2 end
    end
    local okIo, file = pcall(io.open, path, 'rb')
    if okIo and file then
        local data = file:read('*a'); file:close(); return data
    end
    return nil
end
local function autoWrite(path, text)
    local ok = pcall(function() csharp.System.IO.File.WriteAllText(path, text) end)
    if ok then return true end
    local sys = rawget(_G, 'System')
    if sys and sys.IO and sys.IO.File then
        local ok2 = pcall(function() sys.IO.File.WriteAllText(path, text); return true end)
        if ok2 then return true end
    end
    local okIo, file = pcall(io.open, path, 'wb')
    if okIo and file then file:write(text); file:close(); return true end
    return false
end
-- ----------------------------------------------------------- names & state bridge
-- Java writes display-only names and the Lua tick reports the process state used
-- by timed exit. Both stay inside the game process; nothing is sent to the server.
local nextView
local Extras = {
    readAt = -9, sig = '', hooked = false, selfName = '', mode = 'normal',
    names = {'', '', ''}, slots = {}, stateAt = -9,
}
A.extras = Extras
local EXTRA_PRESET = {'领头的羊', '镇山的虎', '远见的鹰'}

local function extraMyUid()
    local v = nil
    local ok = pcall(function() v = GameModules.ModelMgr:GetModel(EModelType.Player):GetUserID() end)
    if not ok or v == nil then
        local ok2, v2 = pcall(function() return GameModules.ModelMgr:GetModel(EModelType.Login):GetUserID() end)
        if ok2 then v = v2 end
    end
    if v ~= nil and tostring(v) ~= '' then return tostring(v) end
    return nil
end

local function extraPresetName(slot, count)
    if count == 3 then
        if slot == 1 then return EXTRA_PRESET[1] end
        if slot == 3 then return EXTRA_PRESET[2] end
        return nil
    end
    return EXTRA_PRESET[slot]
end

local function extraLabel(uid, identity)
    if uid == nil then return nil end
    local id = tostring(uid)
    if id == '' then return nil end
    local me = extraMyUid()
    if me and id == me then
        if Extras.selfName ~= '' then return Extras.selfName end
        return nil
    end
    if Extras.mode == 'normal' then return nil end
    local slot = Extras.slots[id]
    if not slot then return nil end
    local label
    if Extras.mode == 'preset' then
        label = extraPresetName(slot, Extras.count or 4)
    else
        label = Extras.names[slot]
    end
    if type(label) == 'string' and label ~= '' then return label end
    return nil
end

local function extraRoomSeat(view, pd)
    if type(pd) ~= 'table' or type(pd.user) ~= 'table' then return nil end
    local me = type(view) == 'table' and view.my_user_id or nil
    if me == nil then me = extraMyUid() end
    local uid = pd.user.user_id
    if me ~= nil and uid ~= nil and tostring(uid) == tostring(me) then return 0 end
    local data = type(view) == 'table' and (view.enter_room_data or view.room_data) or nil
    local n = data and data.options and tonumber(data.options.player_count) or nil
    if not n and data and type(data.players) == 'table' then n = #data.players end
    if n ~= 3 and n ~= 4 then return nil end
    local myPos = nil
    if type(view) == 'table' and view.look_chair_id ~= nil then
        myPos = tonumber(view.look_chair_id)
        if myPos ~= nil then myPos = myPos - 1 end
    end
    if myPos == nil and data and type(data.players) == 'table' and me ~= nil then
        for _, p in ipairs(data.players) do
            if type(p) == 'table' and type(p.user) == 'table'
                    and p.user.user_id ~= nil and tostring(p.user.user_id) == tostring(me) then
                myPos = tonumber(p.position_at or p.position)
                break
            end
        end
    end
    local pos = tonumber(pd.position_at or pd.position)
    if myPos == nil or pos == nil then return nil end
    local rel = (pos - myPos) % n
    if rel < 0 then rel = rel + n end
    if rel == 0 then return 0 end
    if n == 4 then
        if rel == 1 then return 3 end
        if rel == 2 then return 2 end
        if rel == 3 then return 1 end
    else
        if rel == 1 then return 3 end
        if rel == 2 then return 1 end
    end
    return nil
end

local function extraRoomOverride(view, pd)
    local slot = extraRoomSeat(view, pd)
    if slot == 0 then
        if Extras.selfName ~= '' then return Extras.selfName end
        return nil
    end
    if not slot or Extras.mode == 'normal' then return nil end
    local label
    if Extras.mode == 'preset' then
        local data = type(view) == 'table' and (view.enter_room_data or view.room_data) or nil
        local n = data and data.options and tonumber(data.options.player_count) or nil
        if not n and data and type(data.players) == 'table' then n = #data.players end
        label = extraPresetName(slot, n or Extras.count or 4)
    else
        label = Extras.names[slot]
    end
    if type(label) == 'string' and label ~= '' then return label end
    return nil
end

local function extraPatchClass(cls)
    if type(cls) ~= 'table' then return false end
    local existing = rawget(cls, 'GetPlayerNickName')
    if type(existing) ~= 'function' then
        local okGet, inherited = pcall(function() return cls.GetPlayerNickName end)
        if okGet and type(inherited) == 'function' then existing = inherited end
    end
    if type(existing) ~= 'function' then return false end
    Extras.patched = Extras.patched or {}
    if Extras.patched[cls] then return true end
    Extras.patched[cls] = true
    cls.GetPlayerNickName = function(self, player_data)
        local okOver, over = pcall(extraRoomOverride, self, player_data)
        if okOver and type(over) == 'string' and over ~= '' then return over end
        local okCall, res = pcall(existing, self, player_data)
        if okCall then return res end
        return ''
    end
    return true
end

local function extraFindRoomClass()
    if Extras.roomClass and type(Extras.roomClass.GetPlayerNickName) == 'function' then
        return Extras.roomClass
    end
    local now = os.time()
    if Extras.classScanAt and now - Extras.classScanAt < 5 then
        return Extras.roomClass
    end
    Extras.classScanAt = now
    Extras.candidates = {}
    local loaded = package and package.loaded
    if type(loaded) == 'table' then
        for _, v in pairs(loaded) do
            if type(v) == 'table' and type(v.GetPlayerNickName) == 'function' then
                Extras.candidates[#Extras.candidates + 1] = v
                if type(v.UpdateRoomData) == 'function' then
                    Extras.roomClass = v
                    return v
                end
            end
        end
    end
    for _, name in ipairs({'UIView/Room/Common/RoomPlayerInfoView',
            'UIView/Room/Common/RoomPlayerInfo'}) do
        local ok, v = pcall(require, name)
        if ok and type(v) == 'table' and type(v.GetPlayerNickName) == 'function' then
            Extras.candidates[#Extras.candidates + 1] = v
            if type(v.UpdateRoomData) == 'function' then
                Extras.roomClass = v
                return v
            end
        end
    end
    return Extras.roomClass
end

local function extraPatchChild(child)
    if Extras.patchedChild == child then return true end
    local okMt, mt = pcall(getmetatable, child)
    if okMt and type(mt) == 'table' then
        local cls = mt.__index
        if type(cls) == 'table' and extraPatchClass(cls) then
            Extras.patchedChild = child
            return true
        end
    end
    if extraPatchClass(child) then
        Extras.patchedChild = child
        return true
    end
    return false
end

local function extraFindChild(view)
    if type(view) ~= 'table' then return nil end
    local function isChild(t)
        return type(t) == 'table' and t ~= view
                and type(t.UpdateRoomData) == 'function'
                and type(t.GetPlayerNickName) == 'function'
    end
    for key, v in pairs(view) do
        if type(v) == 'table' then
            if isChild(v) then return v end
            local name = string.lower(tostring(key))
            if string.find(name, 'child', 1, true) or string.find(name, 'view', 1, true)
                    or string.find(name, 'sub', 1, true) or string.find(name, 'player', 1, true)
                    or string.find(name, 'common', 1, true) then
                for _, w in pairs(v) do
                    if isChild(w) then return w end
                end
            end
        end
    end
    return nil
end

local extraInstallHooks
local function extraEnsureRoom()
    if not extraInstallHooks() then return nil end
    local cls = extraFindRoomClass()
    if cls then extraPatchClass(cls) end
    if Extras.candidates then
        for _, candidate in ipairs(Extras.candidates) do extraPatchClass(candidate) end
    end
    local view = nil
    if UIHelper and UIViewDef and type(UIHelper.FindView) == 'function' then
        pcall(function() view = UIHelper.FindView(UIViewDef.Room) end)
    end
    if type(view) ~= 'table' then return nil end
    if Extras.roomView ~= view then
        Extras.roomView = view
        Extras.roomChild = nil
        Extras.patchedChild = nil
    end
    if Extras.roomChild and Extras.patchedChild == Extras.roomChild then
        return Extras.roomChild
    end
    local child = extraFindChild(view)
    if not child then return nil end
    Extras.roomChild = child
    extraPatchChild(child)
    if Extras.mode ~= 'normal' or Extras.selfName ~= '' then
        pcall(function() child:UpdateRoomData() end)
    end
    return child
end

extraInstallHooks = function()
    if Extras.hooked then return true end
    local ok, helper = pcall(function() return CommonHelper end)
    if not ok or type(helper) ~= 'table' or type(helper.GetPlayerNickName) ~= 'function' then return false end
    local original = helper.GetPlayerNickName
    helper.GetPlayerNickName = function(live_type, uid, origin, role_id, identity, mortal, skin, robot, model)
        local okCall, res = pcall(original, live_type, uid, origin, role_id, identity, mortal, skin, robot, model)
        if not okCall then res = origin end
        local okOver, override = pcall(extraLabel, uid, identity)
        if okOver and type(override) == 'string' and override ~= '' then return override end
        return res
    end
    Extras.originalGetPlayerNickName = original
    pcall(function()
        local pm = GameModules.ModelMgr:GetModel(EModelType.Player)
        if pm and type(pm.GetNickName) == 'function' and not Extras.playerModelHooked then
            local orig = pm.GetNickName
            pm.GetNickName = function(self, ...)
                local okCall, res = pcall(orig, self, ...)
                if not okCall then res = '' end
                if Extras.selfName ~= '' then return Extras.selfName end
                return res
            end
            Extras.playerModelHooked = true
        end
    end)
    Extras.hooked = true
    return true
end

local function extraUpdateSlots()
    local view = nil
    if UIHelper and UIViewDef and type(UIHelper.FindView) == 'function' then
        pcall(function() view = UIHelper.FindView(UIViewDef.Room) end)
    end
    if type(view) ~= 'table' then return end
    local data = view.room_data or view.enter_room_data
    if type(data) ~= 'table' or type(data.players) ~= 'table' then return end
    local me = extraMyUid()
    if not me then return end
    local list, myPos = {}, nil
    for _, p in ipairs(data.players) do
        if type(p) == 'table' and type(p.user) == 'table' and p.user.user_id ~= nil then
            local pos = tonumber(p.position_at or p.position)
            if pos then
                local id = tostring(p.user.user_id)
                list[#list + 1] = { id = id, pos = pos }
                if id == me then myPos = pos end
            end
        end
    end
    local n = #list
    if (n ~= 3 and n ~= 4) or myPos == nil then return end
    Extras.count = n
    local slots = {}
    for _, item in ipairs(list) do
        if item.id ~= me then
            local rel = (item.pos - myPos) % n
            if rel < 0 then rel = rel + n end
            local slot = nil
            if n == 4 then
                if rel == 1 then slot = 3
                elseif rel == 2 then slot = 2
                elseif rel == 3 then slot = 1 end
            else
                if rel == 1 then slot = 3
                elseif rel == 2 then slot = 1 end
            end
            if slot then slots[item.id] = slot end
        end
    end
    Extras.slots = slots
end

local function extraRefreshViews()
    if not extraInstallHooks() then return end
    pcall(extraUpdateSlots)
    local child = extraEnsureRoom()
    if child then
        pcall(function() child:UpdateRoomData() end)
        pcall(function()
            if type(child.UpdateLanguage) == 'function' then child:UpdateLanguage() end
        end)
    end
    local view = Extras.roomView
    if type(view) == 'table' then
        pcall(function()
            if type(view.UpdateLanguage) == 'function' then view:UpdateLanguage() end
        end)
    end
end

local function extraRead()
    local _, _, _, _, _, extrasPath = autoPaths()
    if not extrasPath then return end
    local text = autoRead(extrasPath)
    if text == Extras.sig then return end
    local json = codec()
    if not json then return end
    if not text or text == '' then
        Extras.sig = ''
        Extras.selfName = ''
        Extras.mode = 'normal'
        Extras.names = {'', '', ''}
        extraRefreshViews()
        return
    end
    local ok, data = pcall(json.decode, text)
    if not ok or type(data) ~= 'table' then return end
    Extras.sig = text
    Extras.selfName = type(data.selfName) == 'string' and data.selfName or ''
    local mode = data.opponentMode
    if mode ~= 'preset' and mode ~= 'custom' then mode = 'normal' end
    Extras.mode = mode
    local names = {'', '', ''}
    if type(data.opponentNames) == 'table' then
        for i = 1, 3 do
            local v = data.opponentNames[i]
            if type(v) == 'string' then names[i] = v end
        end
    end
    Extras.names = names
    extraRefreshViews()
end

local function extraWriteState(now)
    if now - (Extras.stateAt or -9) < 0.4 then return end
    Extras.stateAt = now
    local _, _, _, _, _, _, statePath = autoPaths()
    if not statePath then return end
    local proc, inGame, final, safe = '', false, false, false
    pcall(function()
        proc = tostring(GameModules.ProceMgr:GetCurrProceType() or '')
        local proce = GameModules.ProceMgr:GetCurrProce()
        local game = nil
        if proce and type(proce.GetGame) == 'function' then game = proce:GetGame() end
        inGame = game ~= nil and game.isGameStart == true
        if UIViewDef and nextView and UIViewDef.GameResultFinal then
            final = nextView(UIViewDef.GameResultFinal) ~= nil
        end
        local normal = EProceStateType and EProceStateType.NormalRoom
        safe = final or (normal ~= nil and proc ~= tostring(normal)) or (normal ~= nil and not inGame)
    end)
    local json = codec()
    if not json then return end
    local ok, text = pcall(json.encode, {
        proc = proc, inGame = inGame and true or false,
        final = final and true or false, safe = safe and true or false,
        at = os.time(),
    })
    if ok then autoWrite(statePath, text) end
end

local function autoAck(id, state, reason)
    local json = codec(); if not json then return end
    local ackPath = select(2, autoPaths()); if not ackPath then return end
    local ok, text = pcall(json.encode, {
        id = tostring(math.floor(tonumber(id) or 0)),
        state = state, reason = reason or '',
    })
    if ok then autoWrite(ackPath, text) end
end
local function autoEnsure()
    if Auto.ready then return true end
    if not (GameModules and GameModules.ProceMgr and Event and InternalEvt
            and EMjActionType and GameModules.ModelMgr) then return false end
    Auto.ready = true
    Auto.now = function()
        local ok, value = pcall(function() return UnityEngine.Time.realtimeSinceStartup end)
        if ok and type(value) == 'number' then return value end
        return os.time()
    end
    Event.AddListener(InternalEvt.update_action_list, function(actions, isShow)
        if actions and isShow then Auto.actions = actions else Auto.actions = nil end
    end)
    -- Per-frame tick. Auto.tick is assigned below once autoTick exists; the
    -- game's Timer drives off UpdateBeat (main thread) and must never be nil.
    local timer = rawget(_G, 'Timer')
    if timer and timer.New then
        pcall(function()
            Auto.timer = timer.New(function() pcall(Auto.tick) end, 0.2, -1)
            if Auto.timer and Auto.timer.Start then Auto.timer:Start() end
        end)
    end
    if not Auto.timer then
        local beat = rawget(_G, 'UpdateBeat')
        if beat and beat.CreateListener and beat.AddListener then
            pcall(function()
                Auto.beatHandle = beat:CreateListener(function() pcall(Auto.tick) end, Auto)
                beat:AddListener(Auto.beatHandle)
                Auto.timer = Auto.beatHandle or true
            end)
        end
    end
    return true
end
local function autoExecute(cmd)
    local action = cmd.action
    local proce = GameModules.ProceMgr:GetCurrProce()
    local game = proce and proce:GetGame()
    if not game then return 'retry', 'no_game' end
    if game.game_type ~= EGameType.Normal then return 'retry', 'not_normal' end
    if not game.isGameStart then return 'retry', 'not_started' end
    local gameTable = game:GetGameTable()
    local model = GameModules.ModelMgr:GetModel(EModelType.NormalGame)
    local localPlayer = gameTable:GetLocalPlayer()
    local lookPlayer = gameTable:GetLookPlayer()
    if not localPlayer or not lookPlayer or localPlayer ~= lookPlayer then return 'retry', 'seat' end
    if game.IsTableHosting and game:IsTableHosting() then return 'retry', 'hosting' end
    if action == 'discard' then
        local oper = nil
        if game.GetComponent then
            local okOper, value = pcall(function() return game:GetComponent("ProceStates/Game/Components/OperComponent") end)
            if okOper then oper = value end
        elseif proce.GetComponent then
            local okOper, value = pcall(function() return proce:GetComponent("ProceStates/Game/Components/OperComponent") end)
            if okOper then oper = value end
        end
        if not oper or not oper.startOperate or oper.waitingServer then return 'retry', 'not_ready' end
        if gameTable:GetCurOperPlayer() ~= localPlayer then return 'retry', 'not_turn' end
        if localPlayer:GetIsRealLiZhi() then return 'retry', 'riichi_auto' end
        localPlayer:UpdateHandIndex()
        local wantFlag = tonumber(cmd.flag)
        local wantLow = tonumber(cmd.low)
        local wantTsumo = cmd.tsumogiri == true
        local target = nil
        for _, card in ipairs(localPlayer.privateList) do
            local flag = card:GetFlag()
            local match = (wantFlag and flag == wantFlag) or
                    ((not wantFlag) and wantLow and (flag % 256) == wantLow)
            if match and not card.disable and not card:IsOutCard() then
                if not target then target = card end
                if wantTsumo and card == localPlayer.lastDrawCard then target = card; break end
            end
        end
        if not target then return 'reject', 'tile_missing' end
        if localPlayer:GetIsLiZhi() and target ~= localPlayer.lastDrawCard then
            return 'reject', 'only_draw'
        end
        local riichi = cmd.riichi == true
        if riichi and localPlayer:GetIsLiZhi() then return 'reject', 'already_riichi' end
        local toIndex = localPlayer:GetMoveIndexByOutCard(target)
        if game.SetIsSelectAction then game:SetIsSelectAction(false) end
        model:ReqOutCard(target:GetFlag(), target:GetIndexOfSet(), toIndex, riichi,
                EMjLiZhiOperate.Normal, false)
        gameTable:OnLocalPlayerReqOutCard()
        oper.waitingServer = true
        oper.reqOutCard = target
        if target.ShowCard then pcall(target.ShowCard, target, false) end
        if riichi then oper.is_li_zhi = true end
        return 'ok'
    elseif action == 'choose' then
        local code = tonumber(cmd.code)
        if not code then return 'reject', 'bad_code' end
        if not Auto.actions then return 'retry', 'no_actions' end
        local info = nil
        for _, item in ipairs(Auto.actions) do
            if item.action == code then info = item; break end
        end
        if not info then return 'retry', 'action_missing' end
        Event.Brocast(InternalEvt.on_click_oper, info.action, info)
        return 'ok'
    elseif action == 'pass' then
        model:ReqGameOpt(EMjActionType.ActionCheck)
        return 'ok'
    end
    return 'reject', 'bad_action'
end
local function autoReportCoords()
    local _, _, coordPath = autoPaths()
    if not coordPath then return end
    local proce = GameModules.ProceMgr:GetCurrProce()
    local game = proce and proce:GetGame()
    local localPlayer, cam, screenW, screenH
    if game and game.game_type == EGameType.Normal and game.isGameStart then
        local gameTable = game.GetGameTable and game:GetGameTable()
        localPlayer = gameTable and gameTable.GetLocalPlayer and gameTable:GetLocalPlayer()
        if game.GetLockCamera then pcall(function() cam = game:GetLockCamera() end) end
        if not cam and game.GetGameCamera then pcall(function() cam = game:GetGameCamera() end) end
    end
    local coords = {}
    if localPlayer and cam and localPlayer.privateList then
        local Screen = UnityEngine and UnityEngine.Screen
        if Screen then pcall(function() screenW = Screen.width; screenH = Screen.height end) end
        if (not screenW or screenW <= 0) and csharp and csharp.Screen then
            pcall(function() screenW = csharp.Screen.width; screenH = csharp.Screen.height end)
        end
        if screenW and screenH and screenW > 0 and screenH > 0 then
            for _, card in ipairs(localPlayer.privateList) do
                local flag = card.GetFlag and card:GetFlag()
                local trans = card.cardTrans
                if flag and flag ~= 0 and trans then
                    local pos = trans.position
                    local ok, sp = pcall(function() return cam:WorldToScreenPoint(pos) end)
                    if ok and sp and (sp.z == nil or sp.z >= 0) then
                        local nx = math.floor((sp.x / screenW) * 10000 + 0.5) / 10000
                        local ny = math.floor(((screenH - sp.y) / screenH) * 10000 + 0.5) / 10000
                        coords[#coords + 1] = {
                            flag = flag, nx = nx, ny = ny,
                            last = (card == localPlayer.lastDrawCard)
                        }
                    end
                end
            end
        end
    end
    -- Action buttons (理/和/鸣/切/自摸/跳过/吃碰杠...): project their top edge
    -- through the same UI camera so the Java overlay can put cat chips above them.
    local buttonCoords = {}
    if screenW and screenH and screenW > 0 and screenH > 0 and UIHelper and UIViewDef
            and UIViewDef.PlayerOper and GameModules.UIMgr and Vector3 then
        local view, uiCam
        pcall(function() view = UIHelper.FindView(UIViewDef.PlayerOper) end)
        pcall(function() uiCam = GameModules.UIMgr:GetCamera() end)
        if view and uiCam then
            local list = view.operList
            if not list and view.uiElemsBinder then list = view.uiElemsBinder.operList end
            if list then
                for idx, go in ipairs(list) do
                    local active = false
                    pcall(function() active = go.activeSelf and true or false end)
                    if active then
                        local sp, topSp
                        pcall(function() sp = uiCam:WorldToScreenPoint(go.transform.position) end)
                        if sp then
                            local half = 0
                            pcall(function()
                                local rt = go.transform
                                local rect = rt.rect
                                local sc = rt.lossyScale
                                if rect and rect.height and sc and sc.y then
                                    half = math.abs(rect.height * sc.y) * 0.5
                                end
                            end)
                            local pos = go.transform.position
                            local topX, topY, topZ = pos.x, pos.y + half, pos.z
                            pcall(function()
                                local up = go.transform.up
                                if up and up.x then
                                    topX = pos.x + up.x * half
                                    topY = pos.y + up.y * half
                                    topZ = pos.z + up.z * half
                                end
                            end)
                            pcall(function()
                                topSp = uiCam:WorldToScreenPoint(Vector3.New(topX, topY, topZ))
                            end)
                            if not topSp then topSp = sp end
                        end
                        if sp and topSp and type(sp.x) == 'number' and type(topSp.y) == 'number' then
                            local nx = math.floor((sp.x / screenW) * 10000 + 0.5) / 10000
                            local ny = math.floor(((screenH - topSp.y) / screenH) * 10000 + 0.5) / 10000
                            if nx > -0.05 and nx < 1.05 and ny > -0.05 and ny < 1.05 then
                                buttonCoords[#buttonCoords + 1] = { idx = idx, nx = nx, ny = ny }
                            end
                        end
                    end
                end
            end
        end
    end
    local parts = {}
    for i, c in ipairs(coords) do
        parts[#parts + 1] = string.format('%d:%d:%d:%d', c.flag,
                math.floor(c.nx * 10000 + 0.5), math.floor(c.ny * 10000 + 0.5),
                c.last and 1 or 0)
    end
    local actionParts = {}
    for i, b in ipairs(buttonCoords) do
        actionParts[#actionParts + 1] = string.format('%d:%d:%d', b.idx,
                math.floor(b.nx * 10000 + 0.5), math.floor(b.ny * 10000 + 0.5))
    end
    local sig = table.concat(parts, ',') .. '|' .. tostring(screenW or 0) .. 'x' .. tostring(screenH or 0)
            .. '|a:' .. table.concat(actionParts, ',')
    local epoch = os.time()
    if sig ~= Auto.lastCoordsSig or epoch ~= Auto.lastCoordEpoch then
        Auto.lastCoordsSig = sig
        Auto.lastCoordEpoch = epoch
        local json = codec()
        if json then
            local okText, text = pcall(json.encode, {
                screenW = screenW or 0, screenH = screenH or 0,
                updated = epoch, coords = coords, actions = buttonCoords
            })
            if okText then autoWrite(coordPath, text) end
        end
    end
end

-- ----------------------------------------------------------- auto next round
-- 大厅自动下一局：在结算界面确认并回到大厅后，按模块设置打开段位场匹配
-- 界面，选择人数（四人/三人）、场次（新星/霞月/炎阳/银河）与东风/半庄，
-- 然后调用游戏自己的开始匹配入口。只调用游戏界面与模型接口，不改通信。
local Next = {
    enabled = false, players = 4, stage = 1, round = 1,
    readAt = -9, actAt = -9, reqAt = -9, startAt = -9, statusAt = -9,
    lastStatus = '', lastAction = '',
}
A.autoNext = Next
local NEXT_STAGE_NAMES = { [1] = '新星', [2] = '霞月', [3] = '炎阳', [4] = '银河' }
local NEXT_ROUND_NAMES = { [1] = '东风战', [2] = '半庄战' }
local NEXT_CONFIRM_TEXT = {
    ['确定'] = true, ['确认'] = true, ['好的'] = true, ['知道了'] = true,
    ['继续'] = true, ['关闭'] = true, ['收下'] = true, ['领取'] = true,
    ['明白'] = true, ['我明白了'] = true, ['下一步'] = true,
    ['返回大厅'] = true, ['确认退出'] = true, ['跳过'] = true,
    ['OK'] = true, ['Ok'] = true, ['ok'] = true,
}
local function nextStatus(text)
    local now = Auto.now and Auto.now() or os.time()
    if text == Next.lastStatus and now - (Next.statusAt or -9) < 2 then return end
    Next.lastStatus = text
    Next.statusAt = now
    local path = select(5, autoPaths())
    if not path then return end
    local json = codec(); if not json then return end
    local ok, data = pcall(json.encode, { text = text, at = os.time() })
    if ok then autoWrite(path, data) end
end
local function nextRead(now)
    if now - (Next.readAt or -9) < 0.35 then return end
    Next.readAt = now
    local path = select(4, autoPaths())
    if not path then return end
    local text = autoRead(path)
    local cfg = nil
    if text and text ~= '' then
        local json = codec()
        if json then
            local ok, data = pcall(json.decode, text)
            if ok and type(data) == 'table' then cfg = data end
        end
    end
    if not cfg then Next.enabled = false; return end
    Next.enabled = cfg.enabled == true
    local players = tonumber(cfg.players)
    if players == 3 or players == 4 then Next.players = players end
    local stage = tonumber(cfg.stage)
    if stage and stage >= 1 and stage <= 4 then Next.stage = math.floor(stage) end
    local round = tonumber(cfg.round)
    if round == 1 or round == 2 then Next.round = math.floor(round) end
end
nextView = function(def)
    if not def or not (UIHelper and UIViewDef and UIHelper.IsViewShow) then return nil end
    local ok, shown = pcall(function() return UIHelper.IsViewShow(def) end)
    if not ok or not shown then return nil end
    local okView, view = pcall(function() return UIHelper.FindView(def) end)
    if okView and view then return view end
    return true
end
local function nextInvoke(def, method)
    local view = nextView(def)
    if view == nil or view == true then return false end
    local fn = view[method]
    if type(fn) ~= 'function' then return false end
    local ok = pcall(fn, view)
    return ok
end
local function nextClickConfirmIn(root)
    if not root then return false end
    local ok, clicked = pcall(function()
        if not (UnityEngine and UnityEngine.UI and typeof) then return false end
        local buttons = root:GetComponentsInChildren(typeof(UnityEngine.UI.Button), true)
        if not buttons then return false end
        local textType = typeof(UnityEngine.UI.Text)
        for i = 0, buttons.Length - 1 do
            local btn = buttons[i]
            if btn and btn.interactable ~= false then
                local go = btn.gameObject
                if go and go.activeInHierarchy then
                    local texts = go:GetComponentsInChildren(textType, true)
                    local hit = false
                    if texts then
                        for j = 0, texts.Length - 1 do
                            local t = texts[j]
                            local s = (t and t.text) or ''
                            s = string.gsub(s, '^%s*(.-)%s*$', '%1')
                            if NEXT_CONFIRM_TEXT[s] then hit = true; break end
                        end
                    end
                    if hit then
                        btn.onClick:Invoke()
                        return true
                    end
                end
            end
        end
        return false
    end)
    return ok and clicked == true
end
local function nextClickViewConfirm(def)
    local view = nextView(def)
    if view == nil then return false end
    if view == true then return false end
    local root = view.ViewGo or view.viewGo or view.gameObject
    if root and nextClickConfirmIn(root) then return true end
    for _, name in ipairs({ 'OnClickOkBtn', 'OnClickOk', 'OnClickClose', 'OnClickExit' }) do
        if type(view[name]) == 'function' then
            if pcall(view[name], view) then return true end
        end
    end
    return false
end
local function nextRoom(now)
    if not (UIHelper and UIViewDef) then return end
    if now - (Next.actAt or -9) < 0.9 then return end
    local cases = {
        { 'GameResultScore', 'OnClickOkBtn', '确认 · 点棒结算' },
        { 'GameResultSingle', 'OnClickOkBtn', '确认 · 单局结算' },
        { 'GameResultLiuJu', 'OnClickOkBtn', '确认 · 流局结算' },
        { 'GameResultVote', 'OnClickOkBtn', '确认 · 投票结束' },
        { 'GameResultFinal', 'OnClickExit', '确认 · 终局结算' },
    }
    for _, item in ipairs(cases) do
        local def = UIViewDef[item[1]]
        if def and nextInvoke(def, item[2]) then
            Next.actAt = now
            nextStatus(item[3])
            return
        end
    end
end
local function nextShowList()
    if not (GameModules and GameModules.UIMgr and GameModules.UIMgr.GetShowedView) then return '' end
    local ok, showeds = pcall(function() return GameModules.UIMgr:GetShowedView() end)
    if not ok or type(showeds) ~= 'table' then return '' end
    local names = {}
    for name, v in pairs(showeds) do
        local okShown, isShown = pcall(function() return v:IsShowed() end)
        if okShown and isShown then names[#names + 1] = tostring(name) end
    end
    return table.concat(names, ',')
end
local function nextHall(now)
    local lobby = nil
    pcall(function() lobby = GameModules.ModelMgr:GetModel(EModelType.Lobby) end)
    if not lobby then nextStatus('等待大厅数据'); return end
    local matching = false
    if lobby.IsMatching then pcall(function() matching = lobby:IsMatching() end) end
    if matching then nextStatus('匹配中 · 等待对局'); return end
    -- 1. 主动确认阻挡大厅的弹窗（段位升级、奖励、提示等）。
    if UIHelper and UIViewDef and now - (Next.actAt or -9) >= 0.8 then
        for _, pair in ipairs({
            { 'StageUpgrade', 'OnClickOkBtn', '确认 · 段位升级' },
            { 'LeisureStageUpgrade', 'OnClickOkBtn', '确认 · 休闲段位升级' },
        }) do
            local def = UIViewDef[pair[1]]
            if def and nextInvoke(def, pair[2]) then
                Next.actAt = now; nextStatus(pair[3]); return
            end
        end
        for _, key in ipairs({ 'Reward', 'Prompt', 'CommonConfirm', 'NormalTip' }) do
            local def = UIViewDef[key]
            if def and nextView(def) ~= nil and nextClickViewConfirm(def) then
                Next.actAt = now; nextStatus('确认 · 弹窗'); return
            end
        end
    end
    -- 2. 段位匹配界面数据与开始匹配。
    local classes = nil
    if lobby.GetStageClassifies then
        local ok, value = pcall(function() return lobby:GetStageClassifies() end)
        if ok then classes = value end
    end
    if not classes or #classes == 0 then
        if now - (Next.reqAt or -9) >= 3 then
            Next.reqAt = now
            pcall(function() lobby:readStageClassifies(true) end)
        end
        nextStatus('读取段位场数据' .. (nextShowList() ~= '' and (' · ' .. nextShowList()) or ''))
        return
    end
    local target = nil
    for _, data in ipairs(classes) do
        if tonumber(data.playerCount) == Next.players
                and tonumber(data.stageType) == Next.stage
                and tonumber(data.round) == Next.round then
            target = data; break
        end
    end
    if not target then nextStatus('未找到所选场次'); return end
    if target.isLock then nextStatus('所选场次未解锁'); return end
    local classifyID = target.id
    if classifyID == nil then
        local keys = {}
        for k in pairs(target) do keys[#keys + 1] = tostring(k) end
        nextStatus('场次数据无效: ' .. table.concat(keys, ','))
        return
    end
    if now - (Next.startAt or -9) < 4 then
        nextStatus('已请求开始匹配 · 等待服务器'); return
    end
    if now - (Next.actAt or -9) < 0.9 then return end
    local view = nil
    if UIHelper and UIViewDef and UIHelper.IsViewShow then
        local okShow, shown = pcall(function() return UIHelper.IsViewShow(UIViewDef.Matching) end)
        if okShow and shown then
            local okView, value = pcall(function() return UIHelper.FindView(UIViewDef.Matching) end)
            if okView then view = value end
        end
    end
    if view and type(view) == 'table' then
        local tabIdx = Next.players == 4 and 1 or 2
        if view.select_tab_idx ~= tabIdx and type(view.OnTabChange) == 'function' then
            pcall(view.OnTabChange, view, tabIdx, view.select_tab_idx)
        end
    end
    local cfgIdx = (Next.stage - 1) * 2 + Next.round
    local started = false
    if view and type(view) == 'table' and type(view.InnerOnClickMathItem) == 'function' then
        local ok = pcall(view.InnerOnClickMathItem, view,
                { stageType = Next.stage, round = Next.round }, target, cfgIdx, Next.players)
        started = ok
    end
    if not started then
        local ok = pcall(function() lobby:startStage(classifyID) end)
        started = ok
    end
    Next.actAt = now
    if started then
        Next.startAt = now
        nextStatus(string.format('开始匹配 · %s · %d 人 · %s',
                NEXT_STAGE_NAMES[Next.stage], Next.players, NEXT_ROUND_NAMES[Next.round]))
    else
        nextStatus('开始匹配失败')
    end
end
local function autoNextTick()
    local now = Auto.now and Auto.now() or os.time()
    nextRead(now)
    if not Next.enabled then
        if Next.lastStatus ~= '' then nextStatus('自动下一局已关闭') end
        return
    end
    local ptype = nil
    local ok, value = pcall(function() return GameModules.ProceMgr:GetCurrProceType() end)
    if ok then ptype = value end
    if ptype == nil then return end
    if ptype == EProceStateType.Hall then
        nextHall(now)
    elseif ptype == EProceStateType.NormalRoom then
        nextRoom(now)
    end
end
local function autoTick()
    if not autoEnsure() then return end
    local now = Auto.now()
    if Auto.lastTick >= 0 and now - Auto.lastTick < 0.08 then return end
    Auto.lastTick = now
    if Extras.readAt < 0 or now - Extras.readAt >= 0.5 then
        Extras.readAt = now
        pcall(extraRead)
        if not Extras.hooked then pcall(extraInstallHooks) end
        pcall(extraEnsureRoom)
    end
    if not Auto.lastCoordAt or now - Auto.lastCoordAt >= 0.15 then
        Auto.lastCoordAt = now
        pcall(autoReportCoords)
    end
    pcall(autoNextTick)
    pcall(extraWriteState, now)
    local cmdPath = autoPaths()
    if not cmdPath then return end
    local text = autoRead(cmdPath)
    if not text or text == '' then return end
    local json = codec(); if not json then return end
    local ok, cmd = pcall(json.decode, text)
    if not ok or type(cmd) ~= 'table' then return end
    local id = tonumber(cmd.id)
    if not id or id == Auto.lastId then return end
    if cmd.action == 'cancel' then Auto.lastId = id; return end
    if type(cmd.expire) == 'number' and os.time() > cmd.expire + 2 then
        Auto.lastId = id
        autoAck(id, 'rejected', 'expired')
        return
    end
    local okRun, status, reason = pcall(autoExecute, cmd)
    if not okRun then
        Auto.lastId = id
        autoAck(id, 'rejected', 'lua_error')
        return
    end
    if status == 'ok' then
        Auto.lastId = id
        autoAck(id, 'submitted', '')
    elseif status == 'reject' then
        Auto.lastId = id
        autoAck(id, 'rejected', reason or 'rejected')
    elseif status == 'retry' then
        -- Report why the adapter is waiting without consuming the command.
        local nowTick = Auto.now()
        if Auto.retryId ~= id or Auto.retryReason ~= reason
                or nowTick - (Auto.retryAt or -9) >= 0.5 then
            Auto.retryId = id
            Auto.retryReason = reason
            Auto.retryAt = nowTick
            autoAck(id, 'retry', reason or 'retry')
        end
    end
end
Auto.tick = autoTick
A.autoTick = autoTick
local autoOriginalOnMessage = A.onMessage
A.onMessage = function(packet)
    pcall(function()
        if not Extras.hooked then extraInstallHooks() end
        if not Extras.readAt or Extras.readAt < 0 then Extras.readAt = 0; extraRead() end
    end)
    autoOriginalOnMessage(packet)
    pcall(function() if autoEnsure() then autoTick() end end)
end

_G.AkagiPlusLocalCosmetics=A
return A
