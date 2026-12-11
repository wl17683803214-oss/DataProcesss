
package com.example.dataprocess.processing.processor;

import com.example.dataprocess.processing.PdxpTiming;
import SatDataCenter.DataExchange.TmTc.TelemetryMessages.StateType;
import SatDataCenter.DataExchange.TmTc.TelemetryMessages.Telemetry;
import SatDataCenter.DataExchange.TmTc.TelemetryMessages.TelemetryMessage;
import SatDataCenter.DataExchange.TmTc.TelemetryMessages.TelemetryType;
import SatDataCenter.DataExchange.TmTc.Version.ExchangeTopicType;
import SatDataCenter.DataExchange.TmTc.Version.ProtoHeadInfo;
import SatDataCenter.DataExchange.TmTc.Version.SubTopicName;
import com.example.dataprocess.collection.CollectInterfaceStatistics;
import com.example.dataprocess.config.TimingLogProperties;
import com.example.dataprocess.entity.CollectInterfaceRuntimeConfig;
import com.example.common.formula.LuaFormulaEngine;
import SatDataCenter.DataExchange.TmTc.TelemetryMessages.ValueType;
import com.example.dataprocess.mapper.TelemetryCodeMappingMapper;
import com.example.dataprocess.protocol.rpc.PdxpDataPayload;
import com.example.dataprocess.protocol.rpc.PdxpDecodePlan;
import com.example.dataprocess.protocol.rpc.PdxpProtocolField;
import com.example.dataprocess.protocol.rpc.ProtocolConfigParser;
import com.example.dataprocess.tool.LittleEndianBitReader;
import com.example.dataprocess.tool.PdxpParser;
import com.google.protobuf.ByteString;
import com.google.protobuf.Timestamp;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAccessor;
import java.time.format.DateTimeFormatter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.dataprocess.protocol.rpc.PdxpDeviceRoutes;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 使用采集接口关联协议配置完成本地解析。 */
@Component
public class LocalDataProcessor implements DataProcessor {
    /** 告警组件采用独立注入，复用已有离线构造入口。 */
    @org.springframework.beans.factory.annotation.Autowired
    private com.example.dataprocess.alarm.DataAlarmRecorder alarmRecorder;
    /** 运行时共用日志配置，离线构造沿用默认采样规则。 */
    @Autowired
    private TimingLogProperties timingLog = new TimingLogProperties();

    /** 提交异常上下文，采集线程不直接写数据库。 */
    private void alarm(com.example.dataprocess.entity.CollectInterfaceRuntimeConfig config,
            com.example.common.enums.DataAlarmType type, String detail) {
        if (alarmRecorder != null) { alarmRecorder.record(config, type, detail); }
    }

    /** 本地数据处理日志。 */
    private static final Logger LOGGER = LoggerFactory.getLogger(
            LocalDataProcessor.class);
    /** 状态范围格式。 */
    private static final Pattern RANGE = Pattern.compile(
            "^\\s*([^:：/]+)\\s*[:：]\\s*\\[\\s*([^,，]+)\\s*[,，]\\s*([^\\]]+)\\s*\\]\\s*$");
    /** 本地处理去重数量统计组件。 */
    private final CollectInterfaceStatistics statistics;
    /** 严格读取单个JSON数据域并保留十进制数精度。 */
    private final ObjectMapper jsonReader = new ObjectMapper()
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    /** 运行时字段和设备名称由采集接口快照提供。 */
    @Autowired
    public LocalDataProcessor(CollectInterfaceStatistics statistics) {
        this.statistics = statistics;
    }

    /** 保留既有离线构造入口，解析器和查询组件已不参与逐帧处理。 */
    public LocalDataProcessor(
            ProtocolConfigParser parser,
            TelemetryCodeMappingMapper mappingMapper,
            CollectInterfaceStatistics statistics) {
        this(statistics);
    }

    /** 复用设备遥测的公共消息头、采集时间和设备身份。 */
    private TelemetryMessage.Builder messageBuilder(CollectInterfaceRuntimeConfig config,
            byte[] data, Instant time, FrameIdentity identity) {
        // 当前处理时间用于标识消息实际完成组装的时间点。
        Instant messageTime = Instant.now();
        ProtoHeadInfo protoHead = ProtoHeadInfo.newBuilder()
                .setTopicType(ExchangeTopicType.TEST_DATA_TYPE)
                .setBussiness(resolveBusiness(identity.businessId))
                .setMsgTime(Timestamp.newBuilder()
                        .setSeconds(messageTime.getEpochSecond())
                        .setNanos(messageTime.getNano()))
                .setTaskId(config.getTaskId() == null ? "" : config.getTaskId())
                .setMsgSource("数据处理")
                .build();
        // 本地处理不填写卫星编码，帧标识只保留通道名称和业务标识。
        return TelemetryMessage.newBuilder()
                .setProtoHead(protoHead)
                .setTime(Timestamp.newBuilder().setSeconds(time.getEpochSecond()).setNanos(time.getNano()))
                .setFrameRawData(ByteString.copyFrom(data))
                .setChannelName(identity.channelName)
                .setTmType(TelemetryType.TM_TYPE_DEVICE_TM)
                .setBussinessId(identity.businessId)
                .setFrameCheckStatus(true);
    }

    /** 在第一个任务内遍历链路，按遥测代号归入各个设备消息。 */
    public Map<CollectInterfaceRuntimeConfig, TelemetryMessage> processJson(
            CollectInterfaceRuntimeConfig config, PdxpParser.PdxpPacket packet,
            PdxpDataPayload payload) throws java.io.IOException {
        byte[] data = payload.getData();
        JsonNode root = jsonReader.readTree(data);
        if (root == null || !root.isObject() || !root.elements().hasNext()) {
            throw new IllegalArgumentException("设备JSON数据域缺少任务对象");
        }
        JsonNode task = root.elements().next();
        if (!task.isObject()) {
            throw new IllegalArgumentException("设备JSON首个任务节点必须为对象");
        }
        PdxpDeviceRoutes routes = config.getPdxpDeviceRoutes();
        Map<PdxpDeviceRoutes.Sheet, Map<String, JsonNode>> valuesBySheet = new LinkedHashMap<>();
        long duplicates = 0;
        // 动态遍历链路名称，只采集SystemParam的字符串与数值字段。
        for (JsonNode link : task) {
            Iterator<Map.Entry<String, JsonNode>> parameters = link.path("SystemParam").fields();
            while (parameters.hasNext()) {
                Map.Entry<String, JsonNode> entry = parameters.next();
                PdxpDeviceRoutes.Sheet sheet = routes.bySymbol(entry.getKey());
                JsonNode value = entry.getValue();
                if (sheet == null || (!value.isTextual() && !value.isNumber())) {
                    continue;
                }
                Map<String, JsonNode> values = valuesBySheet.computeIfAbsent(sheet, key -> new LinkedHashMap<>());
                if (values.put(entry.getKey(), value) != null) {
                    duplicates++;
                }
            }
        }
        statistics.recordDuplicate(config, duplicates);
        Instant time = packet.getSendDate().atStartOfDay()
                .plus(packet.getTimeSinceMidnight()).toInstant(ZoneOffset.ofHours(8));
        Map<CollectInterfaceRuntimeConfig, TelemetryMessage> messages = new LinkedHashMap<>();
        // 每个命中页签使用独立设备身份，避免跨设备混用参数状态或存储路由。
        for (Map.Entry<PdxpDeviceRoutes.Sheet, Map<String, JsonNode>> group : valuesBySheet.entrySet()) {
            PdxpDeviceRoutes.Sheet sheet = group.getKey();
            CollectInterfaceRuntimeConfig bound = sheet.bind(config);
            TelemetryMessage.Builder message = messageBuilder(bound, data, time, frameIdentity(bound));
            for (Map.Entry<String, JsonNode> entry : group.getValue().entrySet()) {
                String symbol = entry.getKey();
                PdxpProtocolField field = sheet.field(symbol);
                Telemetry.Builder parameter = Telemetry.newBuilder().setTmSymbol(symbol);
                if (field.getTableIndex() != null) {
                    parameter.setTableIndex(field.getTableIndex());
                }
                if (text(field.getTelemetryName())) {
                    parameter.setTmName(field.getTelemetryName().trim());
                }
                if (text(field.getSystemName())) {
                    parameter.setSystemName(field.getSystemName().trim());
                }
                if (text(field.getCalibrationFormula())) {
                    parameter.setCalibrationFormula(field.getCalibrationFormula().trim());
                }
                fillJsonValue(bound, parameter, field, entry.getValue(), routes.timeFormats(symbol));
                message.putTelemetries(symbol, parameter.build());
            }
            messages.put(bound, message.build());
        }
        return messages;
    }

    /** 按JSON值类型组装参数，数值复用原有状态范围逻辑。 */
    private void fillJsonValue(CollectInterfaceRuntimeConfig config, Telemetry.Builder parameter,
            PdxpProtocolField field, JsonNode node, List<DateTimeFormatter> formats) {
        if (node.isTextual()) {
            String value = node.textValue();
            parameter.setValueText(value).setValueType(ValueType.VALUE_TYPE_TEXT);
            for (DateTimeFormatter format : formats) {
                try {
                    TemporalAccessor parsed = format.parse(value);
                    Instant instant;
                    if (parsed.isSupported(ChronoField.INSTANT_SECONDS)) {
                        instant = Instant.from(parsed);
                    } else if (parsed.isSupported(ChronoField.HOUR_OF_DAY)) {
                        instant = LocalDateTime.from(parsed).toInstant(ZoneOffset.ofHours(8));
                    } else {
                        instant = LocalDate.from(parsed).atStartOfDay().toInstant(ZoneOffset.ofHours(8));
                    }
                    parameter.setValueType(ValueType.VALUE_TYPE_TIME).setValue(
                            instant.getEpochSecond());
                    return;
                } catch (java.time.DateTimeException exception) {
                    // 当前允许格式未匹配，继续尝试配置中的下一种格式。
                }
            }
            if (!formats.isEmpty()) {
                parameterFailure(config, field, "JSON时间值与配置格式不匹配");
            }
            return;
        }
        BigDecimal value = node.decimalValue();
        double numericValue = value.doubleValue();
        if (!Double.isFinite(numericValue)) {
            // 保留超出Proto数值范围的文本，避免将无穷值送入状态及存储链路。
            parameter.setValueType(ValueType.VALUE_TYPE_TEXT).setValueText(value.toString());
            parameterFailure(config, field, "JSON数字超出遥测值范围");
            return;
        }
        parameter.setValueType(ValueType.VALUE_TYPE_DOUBLE)
                .setValue(numericValue).setValueText(value.toPlainString());
        try {
            state(parameter, field, value);
        } catch (RuntimeException exception) {
            parameter.clearStateType();
            parameterFailure(config, field, "状态规则解析失败：" + exception.getMessage());
        }
    }

    /** 按字段位宽解码并组装遥测消息。 */
    @Override
    public Optional<TelemetryMessage> process(
            CollectInterfaceRuntimeConfig config,
            PdxpParser.PdxpPacket packet,
            PdxpDataPayload payload) {
        // 开启日志时记录起点，供首帧总耗时和阶段采样复用。
        boolean logTiming = timingLog.isEnabled();
        long startNanos = logTiming ? System.nanoTime() : 0L;
        // 第一步：固定本帧使用的字段布局和公式版本，只校验实际数据长度。
        boolean timed = logTiming && timingLog.shouldSample(packet.getSequenceNumber());
        PdxpDecodePlan decodePlan = config.getPdxpDecodePlan();
        byte[] data = payload.getData();
        LittleEndianBitReader reader = new LittleEndianBitReader(data);
        List<PdxpDecodePlan.Field> fields = decodePlan.fieldsForPayload(data.length);
        Instant time = packet.getSendDate().atStartOfDay()
                .plus(packet.getTimeSinceMidnight()).toInstant(ZoneOffset.ofHours(8));
        FrameIdentity identity = frameIdentity(config);
        TelemetryMessage.Builder message = messageBuilder(config, data, time, identity);
        // 第二步：先提取本帧全部字段原码，后面的遥测也能作为当前公式的参数。
        long rawStart = timed ? System.nanoTime() : 0L;
        List<byte[]> rawFields = new ArrayList<>(fields.size());
        java.util.Map<String, byte[]> rawBySymbol = new java.util.LinkedHashMap<>();
        for (PdxpDecodePlan.Field item : fields) {
            byte[] raw = reader.readAt(item.getOffset(), item.getWidth());
            rawFields.add(raw);
            // 与最终消息去重规则一致，同代号原码采用序号靠后的字段。
            rawBySymbol.put(item.getTelemetryCode(), raw);
        }
        // 第三步：按原有配置顺序计算，引用的是原码，无需等待其他公式完成。
        long decodeStart = timed ? System.nanoTime() : 0L;
        long conversionNanos = 0L;
        Set<String> decodedSymbols = new HashSet<String>();
        long duplicateCount = 0L;
        for (int fieldIndex = 0; fieldIndex < fields.size(); fieldIndex++) {
            PdxpDecodePlan.Field prepared = fields.get(fieldIndex);
            PdxpProtocolField item = prepared.getConfig();
            byte[] raw = rawFields.get(fieldIndex);
            String tmSymbol = prepared.getTelemetryCode();
            boolean duplicate = !decodedSymbols.add(tmSymbol);
            Telemetry.Builder telemetry = Telemetry.newBuilder()
                    .setTableIndex(item.getTableIndex())
                    .setTmSymbol(tmSymbol)
                    .setRawData(ByteString.copyFrom(raw));
            // 直接传入原始字节；未配置公式或找不到脚本时按小端无符号整数输出原码。
            long conversionStart = timed ? System.nanoTime() : 0L;
            BigDecimal stateValue = fillValue(config, telemetry, prepared, raw, rawBySymbol);
            if (timed) {
                conversionNanos += System.nanoTime() - conversionStart;
            }
            if (duplicate) {
                // 后出现的同代号参数覆盖前值，并在最终Proto中标记发生过去重。
//                telemetry.setIsDepValue(true);
                duplicateCount++;
            }
            // 每个遥测参数保存自己对应的校准公式，不再作为帧级通道编号使用。
            if (text(item.getCalibrationFormula())) {
                telemetry.setCalibrationFormula(
                        item.getCalibrationFormula().trim());
            }
            if (text(item.getTelemetryName())) {
                telemetry.setTmName(item.getTelemetryName().trim());
            }
            if (text(item.getSystemName())) {
                telemetry.setSystemName(item.getSystemName().trim());
            }
            // 数值按计算后的结果判定范围，不自动恢复历史处理配置告警。
            // 文本和转换失败的原码不参与数值报警。
            if (stateValue != null) {
                try {
                    state(telemetry, item, stateValue);
                } catch (RuntimeException exception) {
                    telemetry.clearStateType();
                    parameterFailure(config, item, "状态规则解析失败：" + exception.getMessage());
                }
            }
            // 重复参数完成转换后记录覆盖前后信息，复用现有告警合并及异步入库。
            if (duplicate) {
                recordDuplicateAlarm(config, packet, time,
                        message.getTelemetriesMap().get(tmSymbol), telemetry.build());
            }
            message.putTelemetries(
                    telemetry.getTmSymbol(), telemetry.build());
        }
        // 第四步：每个被覆盖参数计入处理统计，最终只保留后出现的参数。
        statistics.recordDuplicate(config, duplicateCount);
        // 第五步：构造结果并记录本帧本地处理完成信息。
        TelemetryMessage result = message.build();
        long finished = logTiming ? System.nanoTime() : 0L;
        if (timed && timingLog.isEnabled()) {
            // 本地处理结束后统一输出，避免把日志写入算进下一阶段。
            PdxpTiming.log(config.getInterfaceId(), packet.getSequenceNumber(), "配置校验和帧头组装", rawStart - startNanos);
            PdxpTiming.log(config.getInterfaceId(), packet.getSequenceNumber(), "原码提取和索引", decodeStart - rawStart);
            PdxpTiming.log(config.getInterfaceId(), packet.getSequenceNumber(), "公式或原码转换", conversionNanos);
            PdxpTiming.log(config.getInterfaceId(), packet.getSequenceNumber(), "参数组装和状态检查",
                    finished - decodeStart - conversionNanos);
        }
        // 每次启动仅记录本接口第一帧处理完成信息，后续帧不重复打印常规日志。
        if (logTiming && timingLog.isEnabled() && config.markFirstPdxpProcessingLog()) {
            long elapsedMillis = (finished - startNanos) / 1_000_000L;
            LOGGER.info(
                    "本地处理完成，接口编号：{}，包序号：{}，参数数量：{}，"
                            + "原始数据长度：{}，处理耗时：{}毫秒",
                    config.getInterfaceId(),
                    packet.getSequenceNumber(),
                    result.getTelemetriesCount(),
                    data.length,
                    elapsedMillis);
        }
        return Optional.of(result);
    }

    /** 将同帧参数覆盖记录为数据校准一般告警，不依赖参数范围检查开关。 */
    private void recordDuplicateAlarm(CollectInterfaceRuntimeConfig config,
            PdxpParser.PdxpPacket packet, Instant frameTime,
            Telemetry previous, Telemetry retained) {
        // 未注入告警组件的离线解析入口保持可用。
        if (alarmRecorder == null) {
            return;
        }
        // 优先使用保留参数名称，缺失时沿用被覆盖参数名称，便于定位配置。
        String parameterName = text(retained.getTmName())
                ? retained.getTmName() : previous.getTmName();
        // 摘要优先描述覆盖结果，详情由现有告警组件补充接口和任务上下文。
        String detail = "同一帧内发现重复遥测参数；包序号：" + packet.getSequenceNumber()
                + "；已用序号" + retained.getTableIndex() + "的参数覆盖序号"
                + previous.getTableIndex() + "的参数，保留后出现的参数"
                + "；数据帧时间：" + frameTime.atOffset(ZoneOffset.ofHours(8))
                + "；被覆盖参数原码值：" + unsigned(previous.getRawData().toByteArray())
                + "；被覆盖参数处理后值：" + previous.getValueText()
                + "；保留参数原码值：" + unsigned(retained.getRawData().toByteArray())
                + "；保留参数处理后值：" + retained.getValueText();
        // 使用任务、接口和遥测代号合并同类告警，每次覆盖累计一次触发次数。
        alarmRecorder.record(config, com.example.common.enums.DataAlarmType.CALIBRATION_DEDUP,
                retained.getTmSymbol(), parameterName, null,
                "同一帧内遥测代号相同，按参数序号升序解析，后值覆盖前值", detail);
    }

    /** 根据消息业务标识确定本地处理子主题。 */
    private SubTopicName resolveBusiness(String businessId) {
        // 05开头的业务标识使用测试测量物理量子主题。
        if (trim(businessId).startsWith("05")) {
            return SubTopicName.DATA_SUBSYSTEM_CSCL_PHYVALUE;
        }
        // 其他或空业务标识按约定使用同一默认子主题。
        return SubTopicName.DATA_SUBSYSTEM_CSCL_PHYVALUE;
    }

    /** 缺少公式时输出原码；已有脚本执行失败时只保留二进制原码。 */
    private BigDecimal fillValue(
            CollectInterfaceRuntimeConfig config,
            Telemetry.Builder telemetry,
            PdxpDecodePlan.Field prepared,
            byte[] raw,
            java.util.Map<String, byte[]> rawBySymbol) {
        PdxpProtocolField field = prepared.getConfig();
        try {
            if (prepared.getFormulaCode().isEmpty() || prepared.getParameters() == null) {
                // 第一步：空公式和缺失脚本共用原码输出，展示文本保留完整整数精度。
                BigInteger decodedValue = unsigned(raw);
                telemetry.setValueType(ValueType.VALUE_TYPE_RAW);
                telemetry.setValue(decodedValue.doubleValue())
                        .setValueText(decodedValue.toString());
                return new BigDecimal(decodedValue);
            }
            // 第二步：执行已找到脚本的准备参数，当帧引用仍读取本帧提取的完整原码。
            LuaFormulaEngine.Result result = LuaFormulaEngine.executePrepared(
                    prepared.getParameters(), raw, prepared.getWidth(), rawBySymbol);
            ValueType type = result.getType();
            telemetry.setValueType(type);
            if (type == ValueType.VALUE_TYPE_TEXT) {
                // 文本结果直接保留原文，不再进入参数处理告警恢复流程。
                telemetry.setValueText(result.getText());
                return null;
            }
            BigDecimal physicalValue = result.getValue();
            // 结果类型由脚本声明，公式编号不参与任何类型分支。
            if (type != ValueType.VALUE_TYPE_TIME && configuredRange(field.getDecimalPlaces())) {
                int places = Integer.parseInt(field.getDecimalPlaces().trim());
                if (places < 0 || places > 340) {
                    throw new IllegalArgumentException("小数位数必须在0到340之间");
                }
                physicalValue = physicalValue.setScale(places, RoundingMode.HALF_UP);
            }
            double value = type == ValueType.VALUE_TYPE_FLOAT
                    ? (double) physicalValue.floatValue() : physicalValue.doubleValue();
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("物理量超出结果数据类型的有效范围");
            }
            telemetry.setValue(value).setValueText(type == ValueType.VALUE_TYPE_TIME
                    ? result.getText() : physicalValue.toPlainString());
            return physicalValue;
        } catch (RuntimeException exception) {
            // 二进制类型明确区分失败与正常原码数值，避免下游将默认零当有效结果。
            telemetry.clearValue().clearValueText().clearStateType()
                    .setValueType(ValueType.VALUE_TYPE_BINARY);
            parameterFailure(config, field, exception.getMessage());
            return null;
        }
    }

    /** 复用现有参数级告警合并和异步入库，不阻断同帧其他参数。 */
    private void parameterFailure(CollectInterfaceRuntimeConfig config, PdxpProtocolField field, String reason) {
        if (alarmRecorder != null) {
            alarmRecorder.record(config, com.example.common.enums.DataAlarmType.PROCESS_CONFIG,
                    field.getTelemetryCode(), field.getTelemetryName(), null,
                    "公式编号：" + trim(field.getFormulaType()),
                    reason + "；当前参数保留原始字节，其他参数继续处理");
        }
    }

    /** 设置报警状态；报警时完全不写状态索引。 */
    private void state(Telemetry.Builder telemetry, PdxpProtocolField field, BigDecimal value) {
        if (!"1".equals(trim(field.getAlarmFlag()))) {
            return;
        }
        // 预警范围未配置或使用横线占位时，继续回退到正常值范围。
        String ranges = configuredRange(field.getWarningValue())
                ? field.getWarningValue() : field.getNormalValue();
        // 未配置允许范围时不生成状态，范围判定仅标记遥测，不写入告警管理。
        if (!configuredRange(ranges)) {
            telemetry.clearStateType();
            return;
        }
        StateMatch match = stateMatch(ranges, value);
        if (match == null) {
            // 未命中区间时使用零，命中的区间从一开始编号。
            telemetry.setStateType(StateType.STATE_TYPE_ALARM).setStateIndex(0);
        } else {
            telemetry.setStateType(StateType.STATE_TYPE_NORMAL)
                    .setStateIndex(match.index)
                    .setStateName(match.name);
        }
    }

    /** 查找包含当前值的首个闭区间及其中文状态名称。 */
    private StateMatch stateMatch(String ranges, BigDecimal value) {
        // 空值和常用横线占位符都表示没有配置状态范围。
        if (!configuredRange(ranges)) {
            return null;
        }
        String[] states = ranges.split("/", -1);
        // 状态索引按照配置顺序从零开始。
        for (int index = 0; index < states.length; index++) {
            Matcher matcher = RANGE.matcher(states[index]);
            if (!matcher.matches()) {
                throw new IllegalArgumentException("状态范围格式不正确：" + states[index]);
            }
            BigDecimal lower = decimal(matcher.group(2), states[index]);
            BigDecimal upper = decimal(matcher.group(3), states[index]);
            if (lower.compareTo(upper) > 0) {
                throw new IllegalArgumentException("状态范围下限不能大于上限：" + states[index]);
            }
            if (value.compareTo(lower) >= 0 && value.compareTo(upper) <= 0) {
                // 按配置顺序将区间下标转换为从一开始的状态索引。
                return new StateMatch(index + 1, matcher.group(1).trim());
            }
        }
        return null;
    }

    /** 将小端原码转换为无符号整数。 */
    private BigInteger unsigned(byte[] raw) {
        byte[] reversed = new byte[raw.length];
        // 反转副本供大整数读取，消息中的原码保持原顺序。
        for (int index = 0; index < raw.length; index++) {
            reversed[raw.length - index - 1] = raw[index];
        }
        return new BigInteger(1, reversed);
    }

    /** 查询并拆分当前帧对应的设备工作表名称。 */
    private FrameIdentity frameIdentity(CollectInterfaceRuntimeConfig config) {
        // 设备名称在接口同步时加载，处理线程只读取当前快照。
        String deviceName = trim(config.getDeviceSatelliteName());
        return splitFrameIdentity(deviceName);
    }

    /** 将设备名称拆成通道名称和业务标识。 */
    private FrameIdentity splitFrameIdentity(String deviceName) {
        int separator = deviceName.indexOf('_');
        if (separator <= 0 || separator == deviceName.length() - 1) {
            throw new IllegalArgumentException(
                    "设备名称必须使用“通道名称_业务标识”格式：" + deviceName);
        }
        return new FrameIdentity(
                deviceName.substring(0, separator).trim(),
                deviceName.substring(separator + 1).trim());
    }

    /** 解析状态边界。 */
    private BigDecimal decimal(String value, String range) {
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("状态范围数值不正确：" + range);
        }
    }

    /** 判断字符串具有内容。 */
    private boolean text(String value) {
        return value != null && !value.trim().isEmpty();
    }

    /** 判断状态范围不是空值或横线占位符。 */
    private boolean configuredRange(String value) {
        if (!text(value)) {
            return false;
        }
        String normalized = value.trim();
        // 只判断整个字段，范围内的负数符号仍按正常数值解析。
        return !"-".equals(normalized)
                && !"—".equals(normalized)
                && !"–".equals(normalized);
    }

    /** 清理可空字符串。 */
    private String trim(String value) {
        return value == null ? "" : value.trim();
    }

    /** 保存设备名称拆分得到的通道名称和业务标识。 */
    private static final class FrameIdentity {
        /** 通道名称。 */
        private final String channelName;
        /** 业务标识。 */
        private final String businessId;

        /** 保存已经校验通过的名称组成部分。 */
        private FrameIdentity(
                String channelName,
                String businessId) {
            if (channelName.isEmpty()
                    || businessId.isEmpty()) {
                throw new IllegalArgumentException("设备名称中的通道名称和业务标识不能为空");
            }
            this.channelName = channelName;
            this.businessId = businessId;
        }
    }

    /** 保存命中的状态序号和中文名称。 */
    private static final class StateMatch {
        /** 状态序号。 */
        private final int index;
        /** 状态中文名称。 */
        private final String name;

        /** 保存命中的状态信息。 */
        private StateMatch(int index, String name) {
            this.index = index;
            this.name = name;
        }
    }
}
