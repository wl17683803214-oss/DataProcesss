-- 公式306：以处理时北京时间当天零点为起点，累加天内毫秒数。
-- 原码按小端无符号整数读取，范围0至86399999，处理参数留空。
return {
    code = "306",
    name = "天内毫秒时间转换",
    calculate = function(input)
        -- 第一步：读取毫秒计数，保留精确整数文本。
        local millis = tools.unsigned(input.rawBytes, "LE")
        -- 第二步：输出时间类型，文本保留完整日期及三位毫秒。
        return {
            valueType = "TIME",
            value = millis,
            valueText = tools.todayMillisText(millis)
        }
    end
}
