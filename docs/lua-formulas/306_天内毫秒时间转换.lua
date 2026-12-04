-- 公式306：小端天内毫秒计数转为时间，处理参数留空。
return {
    code = "306",
    name = "天内毫秒时间转换",
    calculate = function(input)
        -- 第一步：读取并校验毫秒计数，禁止跨日。
        local raw = tools.unsigned(input.rawBytes, "LE")
        local value = tonumber(raw)
        assert(value >= 0 and value < 86400000, "天内毫秒数必须在0至86399999之间")
        -- 第二步：从当天零点累计，拆分小时、分钟和秒。
        local hour = math.floor(value / 3600000)
        local minute = math.floor(value / 60000) % 60
        local second = math.floor(value / 1000) % 60
        -- 第三步：只显示时分秒，省略不足一秒的部分。
        local bytes = {
            48 + math.floor(hour / 10), 48 + hour % 10, 58,
            48 + math.floor(minute / 10), 48 + minute % 10, 58,
            48 + math.floor(second / 10), 48 + second % 10
        }
        return {
            valueType = "TIME",
            value = raw,
            valueText = tools.utf8(bytes)
        }
    end
}
