-- A later or out-of-order response must not shorten a cooldown already in force.
local wait = tonumber(ARGV[1])
if redis.call('PTTL', KEYS[1]) < wait then
    redis.call('SET', KEYS[1], '1', 'PX', wait)
end
return 1
