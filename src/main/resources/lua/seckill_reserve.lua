-- 原子预扣：先判重复，再判库存，成功后 DECRBY + SADD
-- 返回：剩余库存 >=0；-1 库存不足；-2 用户重复
local stockKey = KEYS[1]
local usersKey = KEYS[2]
local userId = ARGV[1]
local qty = tonumber(ARGV[2])

if redis.call('SISMEMBER', usersKey, userId) == 1 then
    return -2
end

local stock = tonumber(redis.call('GET', stockKey))
if stock == nil or stock < qty then
    return -1
end

local remain = redis.call('DECRBY', stockKey, qty)
redis.call('SADD', usersKey, userId)
return remain
