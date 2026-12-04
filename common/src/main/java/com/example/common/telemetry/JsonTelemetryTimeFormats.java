package com.example.common.telemetry;

import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 统一校验和编译JSON遥测参数的时间格式。 */
public final class JsonTelemetryTimeFormats {
    private JsonTelemetryTimeFormats() {
    }

    /** 将每个遥测代号关联到按优先级排列的时间格式。 */
    public static Map<String, List<String>> validate(Object value) {
        if (!(value instanceof Map)) {
            throw new IllegalArgumentException("JSON时间格式必须按遥测代号配置");
        }
        Map<String, List<String>> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
            if (!(entry.getKey() instanceof String) || ((String) entry.getKey()).trim().isEmpty()
                    || !(entry.getValue() instanceof List) || ((List<?>) entry.getValue()).isEmpty()) {
                throw new IllegalArgumentException("每个时间遥测代号至少配置一种格式");
            }
            List<String> patterns = new ArrayList<>();
            for (Object pattern : (List<?>) entry.getValue()) {
                if (!(pattern instanceof String) || ((String) pattern).trim().isEmpty()) {
                    throw new IllegalArgumentException("JSON遥测时间格式不能为空");
                }
                // 在保存时校验格式语法，数值时间戳不参与此配置。
                formatter((String) pattern);
                patterns.add((String) pattern);
            }
            result.put((String) entry.getKey(), patterns);
        }
        return result;
    }

    /** 统一使用严格解析，格式可携带时区偏移。 */
    public static DateTimeFormatter formatter(String pattern) {
        if ("ISO_OFFSET_DATE_TIME".equals(pattern)) {
            return DateTimeFormatter.ISO_OFFSET_DATE_TIME;
        }
        try {
            return DateTimeFormatter.ofPattern(pattern, Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("JSON遥测时间格式无效：" + pattern, exception);
        }
    }
}
