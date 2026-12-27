-- 滑动窗口限流（ZSET）：清理窗口外的请求，再判断窗口内的数量
-- KEYS=[limitKey] ARGV=[nowMillis, windowMillis, limit, member]
-- 返回：放行时返回窗口内计数(>=1)；拒绝返回 -1
local key = KEYS[1]
local now = tonumber(ARGV[1])
local window = tonumber(ARGV[2])
local limit = tonumber(ARGV[3])
local member = ARGV[4]

redis.call('ZREMRANGEBYSCORE', key, 0, now - window)
local count = redis.call('ZCARD', key)
if count >= limit then
    redis.call('PEXPIRE', key, window)
    return -1
end

redis.call('ZADD', key, now, member)
redis.call('PEXPIRE', key, window + 1000)
return count + 1
