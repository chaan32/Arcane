-- KEYS: shared cooldown, then (application cooldown, method cooldown, request log) per credential.
-- ARGV: one-second limit, two-minute limit, unique request ID.
local sharedWait = redis.call('PTTL', KEYS[1])
if sharedWait > 0 then
    return {0, sharedWait}
end

local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)
local shortWindow = 1000
local longWindow = 120000
local shortLimit = tonumber(ARGV[1])
local longLimit = tonumber(ARGV[2])
local nextWait = nil

for offset = 2, #KEYS, 3 do
    local log = KEYS[offset + 2]
    local wait = math.max(0, redis.call('PTTL', KEYS[offset]), redis.call('PTTL', KEYS[offset + 1]))
    redis.call('ZREMRANGEBYSCORE', log, '-inf', now - longWindow)

    if redis.call('ZCARD', log) >= longLimit then
        local oldest = redis.call('ZRANGE', log, -longLimit, -longLimit, 'WITHSCORES')
        wait = math.max(wait, tonumber(oldest[2]) + longWindow - now)
    end

    if redis.call('ZCOUNT', log, '(' .. (now - shortWindow), '+inf') >= shortLimit then
        local oldest = redis.call('ZRANGE', log, -shortLimit, -shortLimit, 'WITHSCORES')
        wait = math.max(wait, tonumber(oldest[2]) + shortWindow - now)
    end

    if wait == 0 then
        redis.call('ZADD', log, now, ARGV[3])
        redis.call('PEXPIRE', log, longWindow)
        return {(offset + 1) / 3, 0}
    end
    if nextWait == nil or wait < nextWait then
        nextWait = wait
    end
end

return {0, nextWait}
