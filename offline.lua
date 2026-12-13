-- Standalone catalog and session API for the bundled wardrobe rules.
-- Run from the project root. No Android classes or game process required.
local root = 'app/src/main/assets/'
local dispatch = dofile(root .. 'wardrobe.lua')
local slots = {'头像','头像框','称号','表情','大厅背景','大厅音乐','桌布','牌背','牌面','牌桌边框','手部','立直棒','立直特效','和牌特效','点击特效','鸣牌提示','对局音乐','立直音乐'}
local index, roles, items = {}, {}, {}
for i,slot in ipairs(slots) do index[slot]=i; items[slot]={} end
for line in io.lines(root .. 'catalog.tsv') do
    local kind,group,name=line:match('^(%u)\t([^\t]+)\t([^\t]+)')
    if kind=='R' then roles[group]={['默认造型']=true}
    elseif kind=='S' then roles[group][name]=true
    elseif kind=='D' then items[group][name]=true end
end
items['头像']['跟随角色']=true
local function clone(v)
    if type(v)~='table' then return v end
    local t={}; for k,x in pairs(v) do t[k]=clone(x) end; return t
end
local function validName(name)
    assert(type(name)=='string' and name:match('%S') and not name:match('%c'),'invalid name')
    return name
end
local Session={};Session.__index=Session
local function new()
    return setmetatable({look={hall={role='一色清美',skin='默认造型'},items={}},recent={},stars={},pages={},active='大厅 1',plans={},order={}},Session)
end
function Session:change(op,r)
    local l=self.look
    local state={hall=l.hall,match=l.match,items=l.items,star=self.stars[l.hall.role]}
    if op=='part' then state.source=r.look.hall;state.sourceItems=r.look.items;state.sourceMatch=r.look.match end
    dispatch(state,op,op=='part' and r.part or r)
    if op=='star' then self.stars[l.hall.role]=state.star or nil end
    if state.identity then l.matchTitle=r.look.matchTitle;l.matchFrame=r.look.matchFrame end
    l.hall=state.hall;l.match=state.match
    if state.recent then self.recent[state.recent.role]=state.recent.skin end
    if state.otherRecent then self.recent[state.otherRecent.role]=state.otherRecent.skin end
    return self
end
function Session:select(role,skin,match)
    skin=skin or self.recent[role] or '默认造型'
    assert(roles[role] and roles[role][skin],'unknown role or outfit')
    return self:change(match and 'match' or 'hall',{role=role,skin=skin})
end
function Session:sync() return self:change('sync') end
function Session:star() return self:change('star') end
function Session:equip(slot,name,match)
    assert(index[slot] and (name==nil or name=='默认' or items[slot][name]),'unknown decoration')
    if match then
        assert(slot=='称号' or slot=='头像框','unsupported match slot')
        self.look[slot=='称号' and 'matchTitle' or 'matchFrame']=name
    else
        if name=='默认' then name=nil end
        self.look.items[index[slot]]=name
    end
    return self
end
function Session:view()
    local l=self.look;local s=clone(l)
    s.head=l.items[1] or '默认';s.followHead=s.head=='跟随角色'
    s.frame=l.items[2] or '默认';s.title=l.items[3] or '默认'
    dispatch(s,'view')
    local out={hall=s.hall,match=s.display,items={},page=self.active,starred=self.stars[l.hall.role] or false}
    for i,k in ipairs(slots) do out.items[k]=l.items[i] or '默认' end
    return out
end
function Session:page(name)
    validName(name);if name==self.active then return self end
    local l=self.look
    self.pages[self.active]={hall=clone(l.hall),items={[5]=l.items[5],[6]=l.items[6]}}
    if self.pages[name] then self:change('part',{part='page',look=self.pages[name]}) end
    self.pages[name]=nil;self.active=name;return self
end
function Session:save(name)
    validName(name);if not self.plans[name] then self.order[#self.order+1]=name end
    self.plans[name]=clone(self.look);return self
end
function Session:remove(name)
    assert(self.plans[name],'unknown plan');self.plans[name]=nil
    for i,k in ipairs(self.order) do if k==name then table.remove(self.order,i);break end end
    return self
end
function Session:apply(name,part)
    local source=assert(self.plans[name],'unknown plan')
    if not part or part=='all' then self.look=clone(source);return self:change('suit') end
    local allowed={page=true,portrait=true,identity=true,table=true,effects=true,gear=true,matchOnly=true}
    assert(allowed[part],'unknown group');return self:change('part',{part=part,look=source})
end
function Session:roll(slot,options,ticket)
    assert(index[slot] and #options>0,'empty pool')
    for _,v in ipairs(options) do assert(v=='默认' or items[slot][v],'wrong pool item') end
    local s={options=options,previous=self.look.items[index[slot]] or '默认',ticket=ticket or math.random(1,1000000)}
    return self:equip(slot,dispatch(s,'pick'))
end
return {new=new,roles=roles,items=items,slots=slots}
