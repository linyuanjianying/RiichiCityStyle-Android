local lib=dofile('offline.lua')
local count=0
local function check(ok) assert(ok,'offline check '..(count+1));count=count+1 end
local s=lib.new()
local a,b='一色清美','三宅环奈'
s:select(a,'Beach Date'):star():equip('头像','跟随角色'):select(b,'Lucid Dream',true)
local v=s:view()
check(v.starred and v.match.role==b and v.match.head==a..' · Beach Date')
local tableName=next(lib.items['桌布'])
s:equip('桌布',tableName):save('夏日'):page('冬季'):select(b,'Summer Break')
check(s:view().match.skin=='Summer Break')
s:equip('桌布',nil):page('大厅 1')
check(s:view().hall.role==a and s:view().items['桌布']=='默认')
s:apply('夏日','table');check(s:view().items['桌布']==tableName)
s:roll('桌布',{'默认',tableName},1);check(s:view().items['桌布']=='默认')
s:apply('夏日'):save('夏日');check(#s.order==1 and s:view().match.skin=='Lucid Dream')
s:sync();check(s:view().match.role==a)
s:remove('夏日');check(#s.order==0)
check(not pcall(function()s:select(a,'Lucid Dream')end))
check(not pcall(function()s:equip('不存在','默认')end))
check(not pcall(function()s:apply('夏日')end))
check(lib.new():view().hall.skin=='默认造型')
local nr,ns,nd=0,0,0
for role,skins in pairs(lib.roles) do
 nr=nr+1
 for skin in pairs(skins) do s:select(role,skin);check(s:view().hall.skin==skin);ns=ns+1 end
end
for slot,options in pairs(lib.items) do
 for name in pairs(options) do s:equip(slot,name);check(s:view().items[slot]==name);nd=nd+1 end
end
check(nr==48 and ns==166 and nd==422)
print('Standalone Lua checks passed: '..count)
