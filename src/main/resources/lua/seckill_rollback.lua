-- 补偿回滚：归还 Redis 库存 + 释放用户占位
-- KEYS=[stockKey, usersKey] ARGV=[userId, qty, initialStock]
-- 返回归还后的库存
local stockKey = KEYS[1]
local usersKey = KEYS[2]
local userId = ARGV[1]
local qty = tonumber(ARGV[2])
local initial = tonumber(ARGV[3])

redis.call('SREM', usersKey, userId)

if redis.call('EXISTS', stockKey) == 0 then
    if initial ~= nil then
        redis.call('SET', stockKey, initial)
        return initial
    end
end

local stock = redis.call('INCRBY', stockKey, qty)
if initial ~= nil and stock > initial then
    redis.call('SET', stockKey, initial)
    stock = initial
end
return stock
