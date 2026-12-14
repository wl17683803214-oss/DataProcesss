package com.example.dataprocess.service;

import SatDataCenter.DataExchange.TmTc.TelemetryMessages.Telemetry;
import SatDataCenter.DataExchange.TmTc.TelemetryMessages.TelemetryMessage;
import SatDataCenter.DataExchange.TmTc.TelemetryMessages.ValueType;
import SatDataCenter.DataExchange.TmTc.TelemetryMessages.TelemetryType;
import com.example.common.enums.TelemetryFrameStatus;
import com.example.common.enums.CollectionDataType;
import com.example.common.greptime.TelemetryFrameRecord;
import com.example.common.greptime.TelemetryIdentity;
import com.example.common.greptime.TelemetryParameterRecord;
import com.example.common.greptime.TelemetrySourceType;
import com.example.dataprocess.entity.CollectInterfaceRuntimeConfig;
import com.example.dataprocess.tool.PdxpParser;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashMap;

import com.example.common.telemetry.TelemetryRealtimeEvent;

/** 复用遥测入库与推送的身份、帧状态和参数转换规则。 */
public final class TelemetryRecordFactory {
    private TelemetryRecordFactory() {
    }

    /** 复用本地异常帧的校验，仅组装完整帧。 */
    public static TelemetryRealtimeEvent abnormal(CollectInterfaceRuntimeConfig config,
            PdxpParser.PdxpPacket packet, Timestamp writeTime) {
        // 第一步：校验设备身份和完整外层报文，数据域本身允许解析失败。
        requireConfig(config);
        if (packet == null || CollectionDataType.require(config.getRpcEnabled()) != CollectionDataType.DEVICE) {
            throw new IllegalArgumentException("异常整帧回退需要有效的本地处理报文");
        }
        String identity = TelemetryIdentity.local(config.getDeviceSatelliteId());
        String deviceName = text(config.getDeviceSatelliteName());
        int separator = deviceName.indexOf('_');
        // 第二步：从设备名称提取可展示的通道，历史归属使用已校验的设备主键。
        String channelName = separator > 0 ? deviceName.substring(0, separator).trim() : "";
        TelemetryFrameRecord frame = frame(config, writeTime, TelemetrySourceType.LOCAL, identity,
                TelemetryType.TM_TYPE_DEVICE_TM, deviceName, channelName,
                packet.getRawPacket(), TelemetryFrameStatus.ABNORMAL);
        return new TelemetryRealtimeEvent(frame, Collections.emptyList());
    }

    /** 从无法解析的原报文组装异常整帧，仅用于实时展示。 */
    public static TelemetryRealtimeEvent parseFailure(Long interfaceId, byte[] raw,
            long receivedAtMillis, String reason) {
        // 只记录已知的接口、收包时间和原始字节，未解析出的身份字段留空。
        TelemetryFrameRecord frame = new TelemetryFrameRecord();
        frame.setInterfaceId(interfaceId);
        frame.setSourceTime(new Timestamp(receivedAtMillis));
        frame.setRaw(raw);
        frame.setCheckStatus(TelemetryFrameStatus.ABNORMAL.getValue());
        frame.setParseFailureReason(reason);
        return new TelemetryRealtimeEvent(frame, Collections.emptyList());
    }

    /** 将解析成功的指令响应组装为仅用于实时展示的正常帧。 */
    public static TelemetryRealtimeEvent commandResponse(CollectInterfaceRuntimeConfig config,
            String satelliteCode, byte[] rawFrame, Timestamp writeTime) {
        // 使用报文卫星代号展示来源。协议没有通道名称，沿用空串约定。
        TelemetryFrameRecord frame = frame(config, writeTime, TelemetrySourceType.COMMAND_RESPONSE,
                satelliteCode, null, satelliteCode, null, rawFrame, TelemetryFrameStatus.NORMAL);
        // 指令响应没有遥测参数，复用正常帧缓存和推送链路。
        return new TelemetryRealtimeEvent(frame, Collections.emptyList());
    }

    /** 从解析结果组装帧和参数，实时展示省略参数原码。 */
    public static TelemetryRealtimeEvent processed(CollectInterfaceRuntimeConfig config,
            TelemetryMessage message, byte[] rawFrame, Timestamp writeTime, boolean includeParameterRaw) {
        return processed(config, message, rawFrame, writeTime, includeParameterRaw, null);
    }

    /** 实时链路先按勾选取出少量参数，再组装记录，空集合只生成整帧。 */
    public static TelemetryRealtimeEvent processed(CollectInterfaceRuntimeConfig config,
            TelemetryMessage message, byte[] rawFrame, Timestamp writeTime, boolean includeParameterRaw,
            Set<String> selectedCodes) {
        // 第一步：校验接口与完整采集报文，卫星消息还需匹配试验任务。
        requireConfig(config);
        boolean remote = CollectionDataType.require(config.getRpcEnabled()) == CollectionDataType.SATELLITE;
        if (message == null || !message.hasProtoHead()
                || (remote && !config.getTaskId().equals(message.getProtoHead().getTaskId()))) {
            throw new IllegalArgumentException("遥测消息缺少任务或与采集接口任务不一致");
        }
        if (rawFrame == null || rawFrame.length == 0) {
            throw new IllegalArgumentException("遥测整帧写入缺少完整采集原码");
        }
        TelemetrySourceType source = remote ? TelemetrySourceType.RPC : TelemetrySourceType.LOCAL;
        // 远程身份只使用返回消息的卫星代号，本地继续使用设备卫星主键。
        String identity = remote ? TelemetryIdentity.rpc(message.getSatCode())
                : TelemetryIdentity.local(config.getDeviceSatelliteId());
        // 第二步：帧检查状态与参数告警独立，本地正常结果保持整帧正常。
        TelemetryFrameStatus status = remote && !message.getFrameCheckStatus()
                ? TelemetryFrameStatus.ABNORMAL : TelemetryFrameStatus.NORMAL;
        TelemetryFrameRecord frame = frame(config, writeTime, source, identity, message.getTmType(),
                remote ? displayName(message.getSatName(), message.getSatCode()) : config.getDeviceSatelliteName(),
                remote ? displayName(message.getChannelName(), message.getChannelCode()) : message.getChannelName(),
                rawFrame, status);
        // 第三步：复用协议已有枚举，保存英文枚举名，不重复创建值类型和状态枚举。
        Map<String, Telemetry> telemetries = message.getTelemetriesMap();
        if (selectedCodes != null) {
            // 参数按遥测代号匹配，读取原消息映射而不重新构建完整 Proto。
            Map<String, Telemetry> selected = new LinkedHashMap<>();
            for (String code : selectedCodes) {
                Telemetry telemetry = telemetries.get(code);
                if (telemetry != null) {
                    selected.put(code, telemetry);
                }
            }
            telemetries = selected;
        }
        List<TelemetryParameterRecord> rows = new ArrayList<>(telemetries.size());
        for (Map.Entry<String, Telemetry> entry : telemetries.entrySet()) {
            Telemetry telemetry = entry.getValue();
            TelemetryParameterRecord row = new TelemetryParameterRecord();
            row.setSourceTime(writeTime);
            row.setTaskId(frame.getTaskId());
            row.setSourceType(source.getValue());
            row.setSourceIdentity(identity);
            row.setTelemetryType(message.getTmType().name());
            row.setTelemetryCode(telemetry.getTmSymbol().trim().isEmpty() ? entry.getKey() : telemetry.getTmSymbol());
            row.setTelemetryName(telemetry.getTmName());
            row.setValueType(telemetry.getValueType().name());
            // 二进制保留项和文本没有有效数值，写空值，避免曲线出现虚假的零点。
            boolean withoutNumber = telemetry.getValueType()
                    == SatDataCenter.DataExchange.TmTc.TelemetryMessages.ValueType.VALUE_TYPE_BINARY
                    || telemetry.getValueType()
                    == SatDataCenter.DataExchange.TmTc.TelemetryMessages.ValueType.VALUE_TYPE_TEXT;
            row.setValue(withoutNumber ? null : telemetry.getValue());
            row.setValueText(telemetry.getValueText());
            // 持久化保留完整原码，实时缓存额外保留原码类型供表格显示。
            if (includeParameterRaw || telemetry.getValueType() == ValueType.VALUE_TYPE_RAW) {
                row.setRaw(telemetry.getRawData().toByteArray());
            }
            row.setStateName(telemetry.getStateName());
            row.setStateType(telemetry.getStateType().name());
            row.setStateIndex(telemetry.getStateIndex());
            row.setProcessedAt(writeTime);
            rows.add(row);
        }
        return new TelemetryRealtimeEvent(frame, rows);
    }

    /** 整帧统一保留处理或入库时间和完整二进制原码。 */
    private static TelemetryFrameRecord frame(CollectInterfaceRuntimeConfig config, Timestamp writeTime,
            TelemetrySourceType source, String identity, TelemetryType type,
            String deviceName, String channelName, byte[] raw, TelemetryFrameStatus status) {
        TelemetryFrameRecord frame = new TelemetryFrameRecord();
        frame.setSourceTime(writeTime);
        // 设备在现有非空主键列写入空字符串，兼容存量分表和历史记录。
        frame.setTaskId(source == TelemetrySourceType.LOCAL ? "" : config.getTaskId());
        frame.setInterfaceId(config.getInterfaceId());
        frame.setSourceType(source.getValue());
        frame.setSourceIdentity(identity);
        frame.setTelemetryType(type == null ? null : type.name());
        frame.setDeviceSatelliteName(text(deviceName));
        frame.setChannelName(text(channelName));
        frame.setRaw(raw);
        frame.setCheckStatus(status.getValue());
        return frame;
    }

    /** 设备仅校验采集接口，卫星及指令响应沿用任务校验。 */
    private static void requireConfig(CollectInterfaceRuntimeConfig config) {
        if (config == null || config.getInterfaceId() == null || config.getInterfaceId() <= 0) {
            throw new IllegalArgumentException("遥测写入缺少有效采集接口");
        }
        if (CollectionDataType.require(config.getRpcEnabled()) != CollectionDataType.DEVICE
                && (config.getTaskId() == null || config.getTaskId().trim().isEmpty())) {
            throw new IllegalArgumentException("遥测写入缺少有效任务或采集接口");
        }
    }

    /** 远程名称缺失时显示返回编码。 */
    private static String displayName(String name, String code) {
        return name == null || name.trim().isEmpty() ? code : name;
    }

    /** 文本空值沿用原存储的空串约定。 */
    private static String text(String value) {
        return value == null ? "" : value;
    }
}
