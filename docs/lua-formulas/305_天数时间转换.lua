-- 公式305：以2000年1月1日零点为起点，累加原码表示的天数。
-- 原码按小端无符号整数读取，处理参数留空，0表示起点当天。
return {
    code = "305",
    name = "天数时间转换",
    calculate = function(input)
        -- 第一步：读取天数，保留精确整数文本。
        local days = tools.unsigned(input.rawBytes, "LE")
        -- 第二步：输出时间类型，数值保留天数，文本为对应日期零点。
        return {
            valueType = "TIME",
            value = days,
            valueText = tools.dayTimeText(days)
        }
    end
}
