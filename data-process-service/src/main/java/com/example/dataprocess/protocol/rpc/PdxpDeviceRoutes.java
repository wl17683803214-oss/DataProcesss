package com.example.dataprocess.protocol.rpc;

import com.example.common.telemetry.JsonTelemetryTimeFormats;
import com.example.dataprocess.entity.CollectInterfaceRuntimeConfig;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 接口启动时生成的设备页签和参数路由。 */
public final class PdxpDeviceRoutes {
    private final Map<String, Sheet> sheetsByBid = new LinkedHashMap<>();
    private final Map<String, Sheet> sheetsBySymbol = new LinkedHashMap<>();
    private final Map<String, List<DateTimeFormatter>> timeFormats = new LinkedHashMap<>();

    /** 按接口格式构建路由并检查无法唯一定位的配置。 */
    public PdxpDeviceRoutes(List<Sheet> sheets, boolean json, JsonNode formats) {
        if (sheets.isEmpty()) {
            throw new IllegalArgumentException("协议至少选择一个设备页签");
        }
        for (Sheet sheet : sheets) {
            if (json) {
                // JSON根据遥测代号查找所属页签。
                for (String symbol : sheet.fields.keySet()) {
                    if (sheetsBySymbol.putIfAbsent(symbol, sheet) != null) {
                        throw new IllegalArgumentException("JSON遥测代号在多个页签中重复：" + symbol);
                    }
                }
            } else if (sheetsByBid.putIfAbsent(sheet.bid, sheet) != null) {
                throw new IllegalArgumentException("设备页签BID重复：" + sheet.bid);
            }
        }
        if (json && formats != null && formats.isObject()) {
            formats.fields().forEachRemaining(entry -> {
                List<DateTimeFormatter> parsers = new ArrayList<>();
                entry.getValue().forEach(pattern ->
                        parsers.add(JsonTelemetryTimeFormats.formatter(pattern.asText())));
                timeFormats.put(entry.getKey(), Collections.unmodifiableList(parsers));
            });
        }
    }

    /** 按包头BID定位原码页签。 */
    public Sheet byBid(String bid) {
        Sheet sheet = sheetsByBid.get(bid);
        if (sheet == null) {
            throw new IllegalArgumentException("协议未配置包头BID对应的设备页签：" + bid);
        }
        return sheet;
    }

    /** 按遥测代号定位JSON参数所属页签。 */
    public Sheet bySymbol(String symbol) {
        return sheetsBySymbol.get(symbol);
    }

    /** 返回时间参数预编译的允许格式。 */
    public List<DateTimeFormatter> timeFormats(String symbol) {
        return timeFormats.getOrDefault(symbol, Collections.emptyList());
    }

    /** 拼接现有消息处理链路使用的设备通道与业务标识。 */
    public static String fullName(String name, String code) {
        return name != null && name.contains("_") ? name : name + "_" + code;
    }

    /** 单个页签的身份、原码计划与JSON参数索引。 */
    public static final class Sheet {
        private final long id;
        private final String fullName;
        private final String bid;
        private final PdxpDecodePlan decodePlan;
        private final Map<String, PdxpProtocolField> fields = new LinkedHashMap<>();

        /** 预构建参数索引，同页重复代号沿用后项。 */
        public Sheet(long id, String name, String code, List<PdxpProtocolField> fields, PdxpDecodePlan decodePlan) {
            this.id = id;
            this.fullName = fullName(name, code);
            this.bid = this.fullName.substring(this.fullName.indexOf('_') + 1).toUpperCase(Locale.ROOT);
            this.decodePlan = decodePlan;
            for (PdxpProtocolField field : fields) {
                if (field.getTelemetryCode() != null && !field.getTelemetryCode().trim().isEmpty()) {
                    this.fields.put(field.getTelemetryCode().trim(), field);
                }
            }
        }

        /** 读取遥测参数定义。 */
        public PdxpProtocolField field(String symbol) {
            return fields.get(symbol);
        }

        /** 固定当前页签的设备身份，使校准、存储和消息沿用同一设备。 */
        public CollectInterfaceRuntimeConfig bind(CollectInterfaceRuntimeConfig config) {
            CollectInterfaceRuntimeConfig bound = config.snapshotForTask(config.getTaskId());
            bound.setDeviceSatelliteId(id);
            bound.setDeviceSatelliteName(fullName);
            bound.setPdxpDecodePlan(decodePlan);
            return bound;
        }
    }
}
