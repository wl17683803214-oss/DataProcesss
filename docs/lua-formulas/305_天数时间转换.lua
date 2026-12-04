-- 公式305：以2000年1月1日为起点累加天数，处理参数留空。
return {
    code = "305",
    name = "天数时间转换",
    calculate = function(input)
        -- 第一步：读取小端天数并校验日期上限。
        local raw = tools.unsigned(input.rawBytes, "LE")
        local days = tonumber(raw)
        assert(days >= 0 and days <= 2921939, "天数超出2000年至9999年的日期范围")
        -- 第二步：按公历四百年周期换算，使用三月起始年份处理闰日。
        local z = days + 730425
        local era = math.floor(z / 146097)
        local doe = z - era * 146097
        local yoe = math.floor((doe - math.floor(doe / 1460) + math.floor(doe / 36524) - math.floor(doe / 146096)) / 365)
        local year = yoe + era * 400
        local doy = doe - (365 * yoe + math.floor(yoe / 4) - math.floor(yoe / 100))
        local mp = math.floor((5 * doy + 2) / 153)
        local day = doy - math.floor((153 * mp + 2) / 5) + 1
        local month = mp + 3
        if mp >= 10 then
            month = mp - 9
        end
        if month <= 2 then
            year = year + 1
        end
        -- 第三步：生成年月日文本字节，复用现有UTF-8工具。
        local bytes = {
            48 + math.floor(year / 1000),
            48 + math.floor(year / 100) % 10,
            48 + math.floor(year / 10) % 10,
            48 + year % 10, 45,
            48 + math.floor(month / 10), 48 + month % 10, 45,
            48 + math.floor(day / 10), 48 + day % 10
        }
        return {
            valueType = "TIME",
            value = raw,
            valueText = tools.utf8(bytes)
        }
    end
}
