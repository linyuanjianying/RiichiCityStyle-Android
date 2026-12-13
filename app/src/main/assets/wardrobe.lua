-- Adapted from RiichiCityStyle v0.1.3, local appearance rules (Apache-2.0).
-- Android uses catalog names. Missing overrides follow the hall.
local function copy(r)
    return {role=r.role, skin=r.skin}
end
local function hallRole(s)
    return s.hall or s.match
end
local function rememberWear(s, r, selectForMatch)
    local hall = hallRole(s)
    if hall.role == r.role then hall.skin = r.skin end
    if selectForMatch or (s.match and s.match.role == r.role) then
        s.match = copy(r)
    end
    s.recent = copy(r)
end
local function currentHead(s)
    if s.followHead then
        local h = hallRole(s)
        return h.role .. ' · ' .. h.skin
    end
    return s.head
end
-- The hall owns the portrait, background and music. Table and profile
-- selections live outside the page. Group presets replace only their slots.
local function applyPart(s, part)
    local first, last = 1, 0
    if part == 'page' then first,last = 5,6
    elseif part == 'identity' then first,last = 1,4
    elseif part == 'table' then first,last = 7,12
    elseif part == 'effects' then first,last = 13,18
    elseif part == 'gear' then first,last = 1,18 end
    if part == 'page' or part == 'portrait' then
        s.hall = copy(s.source)
        rememberWear(s, s.hall, false)
    end
    if part == 'matchOnly' then
        if s.sourceMatch then rememberWear(s,s.sourceMatch,true) else s.match=nil end
    end
    s.identity = part == 'identity' or part == 'gear' or part == 'matchOnly'
    for i=first,last do s.items[i] = s.sourceItems[i] end
    return s
end

-- An explicit pool has priority. Skip the current value when there is a choice.
local function pick(s)
    local n = #s.options
    if n == 0 then return s.previous end
    if n == 1 then return s.options[1] end
    local skip = 0
    for i=1,n do
        if s.options[i] == s.previous then skip=i; break end
    end
    if skip > 0 then n=n-1 end
    local i = 1 + (s.ticket % n)
    if skip > 0 and i >= skip then i=i+1 end
    return s.options[i]
end

local function dispatch(s, op, r)
    if op == 'part' then return applyPart(s,r) end
    if op == 'pick' then return pick(s) end
    if op == 'wear' then
        rememberWear(s, r, false)
    elseif op == 'hall' then
        s.hall = copy(r)
        rememberWear(s, r, false)
    elseif op == 'match' then
        rememberWear(s, r, true)
    elseif op == 'sync' then
        s.match = nil
    elseif op == 'suit' then
        rememberWear(s, hallRole(s), false)
        if s.match then s.otherRecent = copy(s.match) end
    elseif op == 'star' then
        s.star = not s.star
    elseif op == 'view' then
        s.display = copy(s.match or hallRole(s))
        s.display.head = currentHead(s)
        s.display.title = s.matchTitle or s.title
        s.display.frame = s.matchFrame or s.frame
    end
    return s
end
return dispatch
