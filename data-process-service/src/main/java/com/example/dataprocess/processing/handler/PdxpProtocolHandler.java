package com.example.dataprocess.processing.handler;

import com.example.dataprocess.processing.PdxpTiming;
import SatDataCenter.DataExchange.TmTc.TelemetryMessages.TelemetryMessage;
import SatDataCenter.DataExchange.TmTc.TelecommandMessages.TcCommunicateResultMessage;
import com.example.common.enums.CollectionDataType;
import com.example.common.enums.DataAlarmType;
import com.example.common.enums.TelemetryHeaderPosition;
import com.example.common.enums.DevicePayloadFormat;
import com.example.dataprocess.collection.CollectInterfaceStatistics;
import com.example.dataprocess.collection.CurrentExperimentTaskCache;
import com.example.dataprocess.collection.ReceivedDatagram;
import com.example.dataprocess.config.PdxpFramingProperties;
import com.example.dataprocess.config.CommandResponseProperties;
import com.example.dataprocess.config.TimingLogProperties;
import com.example.dataprocess.protocol.command.CommandResponseParser;
import com.example.dataprocess.entity.CollectInterfaceRuntimeConfig;
import com.example.dataprocess.processing.processor.DataProcessor;
import com.example.dataprocess.processing.processor.LocalDataProcessor;
import com.example.dataprocess.processing.processor.RpcDataProcessor;
import com.example.dataprocess.service.CalibrationProcessingService;
import com.example.dataprocess.service.IoTDBTelemetryStorageService;
import com.example.dataprocess.service.TelemetryMessageService;
import com.example.dataprocess.processing.dispatcher.TelemetryResultDispatcher;
import com.example.dataprocess.protocol.rpc.PdxpDataPayload;
import com.example.dataprocess.protocol.rpc.PdxpDataPayloadParser;
import com.example.dataprocess.tool.PdxpParser;
import com.example.dataprocess.tool.TcpTool;
import com.example.dataprocess.tool.UdpTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.BooleanSupplier;

/** PDXP统一接收入口，按采集数据类型分流设备、卫星和指令响应。 */
@Component
public class PdxpProtocolHandler implements ProtocolHandler {
    /** 全部采集接口共用当前任务缓存，收包时固定归属。 */
    @org.springframework.beans.factory.annotation.Autowired
    private CurrentExperimentTaskCache currentTaskCache;
    /** 运行环境注入同一份拆帧配置，离线构造时保持既有默认长度。 */
    private PdxpFramingProperties framingProperties = new PdxpFramingProperties();
    /** 指令响应保留独立传输头长度，避免套用设备和卫星的遥测拆帧参数。 */
    private CommandResponseProperties commandResponseProperties = new CommandResponseProperties();
    /** 运行时共用日志配置，离线构造沿用默认采样规则。 */
    @org.springframework.beans.factory.annotation.Autowired
    private TimingLogProperties timingLog = new TimingLogProperties();

    /** 运行时绑定指令响应拆帧参数，离线调用沿用无附加头默认值。 */
    @org.springframework.beans.factory.annotation.Autowired
    public void setCommandResponseProperties(CommandResponseProperties properties) {
        this.commandResponseProperties = properties;
    }

    @org.springframework.beans.factory.annotation.Autowired
    public void setFramingProperties(PdxpFramingProperties framingProperties) {
        this.framingProperties = framingProperties;
    }

    /** 告警组件采用独立注入，复用已有离线构造入口。 */
    @org.springframework.beans.factory.annotation.Autowired
    private com.example.dataprocess.alarm.DataAlarmRecorder alarmRecorder;

    /** 提交异常上下文，采集线程不直接写数据库。 */
    private void alarm(com.example.dataprocess.entity.CollectInterfaceRuntimeConfig config,
            com.example.common.enums.DataAlarmType type, String detail) {
        if (alarmRecorder != null) { alarmRecorder.record(config, type, detail); }
    }


    /** PDXP传输协议。 */
    private static final int TRANSFER_PROTOCOL_PDXP = 2;
    /** PDXP协议日志。 */
    private static final Logger LOGGER = LoggerFactory.getLogger(
            PdxpProtocolHandler.class);
    /** 采集统计。 */
    private final CollectInterfaceStatistics statistics;
    /** 数据处理线程池。 */
    private final ThreadPoolExecutor dataProcessExecutor;
    /** 遥测入库和消息发送的独立异步调度服务。 */
    private final TelemetryResultDispatcher resultDispatcher;
    /** 本地数据处理器。 */
    private final LocalDataProcessor localProcessor;
    /** RPC数据处理器。 */
    private final RpcDataProcessor rpcProcessor;
    /** 按遥测参数校准公式执行野值检测的服务。 */
    private final CalibrationProcessingService calibrationProcessingService;
    /** 运行环境使用独立结果线程池。 */
    @org.springframework.beans.factory.annotation.Autowired
    public PdxpProtocolHandler(
            CollectInterfaceStatistics statistics,
            @Qualifier("dataProcessExecutor")
            ThreadPoolExecutor dataProcessExecutor,
            TelemetryResultDispatcher resultDispatcher,
            LocalDataProcessor localProcessor,
            RpcDataProcessor rpcProcessor,
            CalibrationProcessingService calibrationProcessingService) {
        // 处理线程只保留业务处理和任务提交职责。
        this.statistics = statistics;
        this.dataProcessExecutor = dataProcessExecutor;
        this.resultDispatcher = resultDispatcher;
        this.localProcessor = localProcessor;
        this.rpcProcessor = rpcProcessor;
        this.calibrationProcessingService = calibrationProcessingService;
    }

    /** 保留已有离线构造入口，由直接执行器确定结果任务执行时机。 */
    public PdxpProtocolHandler(CollectInterfaceStatistics statistics,
            ThreadPoolExecutor dataProcessExecutor, IoTDBTelemetryStorageService storageService,
            LocalDataProcessor localProcessor, RpcDataProcessor rpcProcessor,
            CalibrationProcessingService calibrationProcessingService,
            TelemetryMessageService messageService) {
        // 离线入口复用统一提交逻辑，运行环境始终选择上方异步构造器。
        this(statistics, dataProcessExecutor,
                new TelemetryResultDispatcher(storageService, messageService, Runnable::run, Runnable::run),
                localProcessor, rpcProcessor, calibrationProcessingService);
    }

    /** 返回PDXP接收处理器支持的传输协议。 */
    @Override
    public List<Integer> supportedTransferProtocols() {
        return Collections.singletonList(TRANSFER_PROTOCOL_PDXP);
    }

    /** 创建一个UDP PDXP协议会话。 */
    @Override
    public UdpSession createUdpSession(
            CollectInterfaceRuntimeConfig config,
            UdpTool.DatagramEndpoint endpoint) {
        return packet -> submit(config, packet.getData(), "UDP");
    }

    /** 创建一个TCP PDXP协议会话。 */
    @Override
    public TcpSession createTcpSession(CollectInterfaceRuntimeConfig config) {
        // 指令响应当前按已约定的UDP报文格式接收，直接创建会话也需校验。
        if (CollectionDataType.require(config.getRpcEnabled()) == CollectionDataType.COMMAND_RESPONSE) {
            throw new IllegalArgumentException("指令响应采集必须使用UDP传输方式");
        }
        return (connection, running) -> receiveTcpPackets(
                config, connection, running);
    }

    /** 从TCP字节流持续恢复完整PDXP包。 */
    private void receiveTcpPackets(
            CollectInterfaceRuntimeConfig config,
            TcpTool.TcpConnection connection,
            BooleanSupplier running) throws IOException {
        while (running.getAsBoolean() && connection.isOpen()) {
            // TCP恢复完整帧时使用与后续业务处理一致的传输头长度。
            try {
                PdxpParser.PdxpPacket packet = connection.receivePdxpPacket(
                        framingProperties.select(config.getRpcEnabled()).getTransportHeaderLength());
                submit(config, packet.getRawPacket(), "TCP");
            } catch (PdxpParser.TcpFrameParseException exception) {
                // 已收到完整定界帧时推送原码，连接异常继续交给原有处理逻辑。
                reportParseFailure(config, exception.getRawFrame(), System.currentTimeMillis(),
                        "TCP定界帧解析失败：" + exception.getMessage());
                throw exception;
            }
        }
    }

    /** 统计完整报文并提交PDXP业务处理线程池。 */
    private void submit(
            CollectInterfaceRuntimeConfig config,
            byte[] packetData,
            String transferName) {
        // 传输层字节用于秒级速率，采集量要等解析出完整PDXP帧后再累计。
        statistics.recordReceivedBytes(config, packetData.length);
        // 设备按包头BID归属，卫星遥测在解析到实际代号后从任务快照匹配。
        CollectionDataType dataType = CollectionDataType.require(config.getRpcEnabled());
        CurrentExperimentTaskCache.Snapshot taskSnapshot =
                currentTaskCache == null || dataType == CollectionDataType.DEVICE
                        ? null : currentTaskCache.currentSnapshot();
        String taskId = config.getTaskId();
        if (dataType == CollectionDataType.DEVICE) {
            taskId = "";
        } else if (taskSnapshot != null) {
            taskId = dataType == CollectionDataType.SATELLITE ? null : taskSnapshot.getTaskId();
        }
        ReceivedDatagram datagram = new ReceivedDatagram(config.snapshotForTask(taskId), packetData);
        try {
            // 开启计时后才记录入队起点，拆包成功后按包序号判断是否输出。
            long queuedAt = timingLog.isEnabled() ? System.nanoTime() : 0L;
            dataProcessExecutor.execute(() -> handle(datagram, queuedAt, taskSnapshot));
        } catch (RejectedExecutionException exception) {
            alarm(config, com.example.common.enums.DataAlarmType.PROCESS_QUEUE, "处理线程池已满，当前报文被拒绝");
            LOGGER.error("数据处理线程池已满，本次PDXP {}报文已拒绝，接口编号：{}",
                    transferName, config.getInterfaceId(), exception);
        }
    }

    /** 解析一个传输报文，并逐个处理其中的PDXP包。 */
    public void handle(ReceivedDatagram datagram) {
        // 直接处理报文时同样固定一次任务快照。
        handle(datagram, 0L, currentTaskCache == null ? null : currentTaskCache.currentSnapshot());
    }

    /** 解析失败时独立记录告警并提交实时异常整帧。 */
    private void reportParseFailure(CollectInterfaceRuntimeConfig config, byte[] raw,
            long receivedAtMillis, String reason) {
        alarm(config, DataAlarmType.PACKET_PARSE, "报文长度：" + raw.length + "；" + reason);
        resultDispatcher.submitParseFailureFrame(config.getInterfaceId(), raw, receivedAtMillis, reason);
    }

    /** 分开测量线程池排队和协议拆包。 */
    private void handle(ReceivedDatagram datagram, long queuedAt,
            CurrentExperimentTaskCache.Snapshot taskSnapshot) {
        long parseStart = queuedAt == 0L ? 0L : System.nanoTime();
        // 复用同一份报文字节用于拆包及失败时的实时展示。
        byte[] raw = datagram.getData();
        List<PdxpParser.PdxpPacket> packets;
        try {
            // 指令响应由接口类型确定，仅按固定包头及长度字段拆包。
            int headerLength = transportHeaderLength(datagram.getInterfaceConfig());
            if (CollectionDataType.require(datagram.getInterfaceConfig().getRpcEnabled())
                    == CollectionDataType.COMMAND_RESPONSE) {
                packets = PdxpParser.parseTransportUdpByLength(raw, headerLength);
            } else {
                // 设备和卫星复用通用PDXP解析入口，TCP已完成定界及反转义。
                packets = PdxpParser.parseTransportUdp(raw, headerLength);
            }
        } catch (Exception exception) {
            reportParseFailure(datagram.getInterfaceConfig(), raw, datagram.getReceivedAtMillis(),
                    "PDXP报文解析失败：" + exception.getMessage());
            LOGGER.error("PDXP报文解析失败，异常帧暂未写入GreptimeDB，接口编号：{}",
                    datagram.getInterfaceConfig().getInterfaceId(), exception);
            return;
        }

        if (packets.isEmpty()) {
            reportParseFailure(datagram.getInterfaceConfig(), raw, datagram.getReceivedAtMillis(),
                    "PDXP报文结构不完整，未形成完整报文");
            LOGGER.warn("PDXP报文结构不完整，异常帧暂未写入GreptimeDB，接口编号：{}",
                    datagram.getInterfaceConfig().getInterfaceId());
            return;
        }

        long parseEnd = queuedAt == 0L ? 0L : System.nanoTime();
        for (PdxpParser.PdxpPacket packet : packets) {
            if (queuedAt != 0L && timingLog.shouldSample(packet.getSequenceNumber())) {
                Long interfaceId = datagram.getInterfaceConfig().getInterfaceId();
                PdxpTiming.log(interfaceId, packet.getSequenceNumber(), "处理排队", parseStart - queuedAt);
                PdxpTiming.log(interfaceId, packet.getSequenceNumber(), "PDXP拆包", parseEnd - parseStart);
            }
            // 卫星帧在获得归属后累计采集量，其他帧按收包时的任务累计。
            CollectionDataType dataType = CollectionDataType.require(datagram.getInterfaceConfig().getRpcEnabled());
            if (dataType != CollectionDataType.SATELLITE) {
                statistics.recordCollection(datagram.getInterfaceConfig());
            }
            // 先按采集类型分流，指令响应直接组装并发送消息。
            if (dataType == CollectionDataType.COMMAND_RESPONSE) {
                handleCommandResponse(datagram.getInterfaceConfig(), packet);
            } else {
                handleNormalPacket(datagram.getInterfaceConfig(), packet, dataType, taskSnapshot,
                        datagram.getReceivedAtMillis());
            }
        }
    }

    /** 按采集类型选择UDP传输头长度。 */
    private int transportHeaderLength(CollectInterfaceRuntimeConfig config) {
        // 指令响应配置独立长度，设备与卫星继续复用已有分组。
        if (CollectionDataType.require(config.getRpcEnabled()) == CollectionDataType.COMMAND_RESPONSE) {
            return commandResponseProperties.getTransportHeaderLength();
        }
        return framingProperties.select(config.getRpcEnabled()).getTransportHeaderLength();
    }

    /** 解析完整指令响应并提交已有消息队列，失败帧不累计处理成功量。 */
    private void handleCommandResponse(CollectInterfaceRuntimeConfig config,
            PdxpParser.PdxpPacket packet) {
        try {
            // 第一步：解析报文中的任务编号和指令执行结果，组装发送消息。
            TcCommunicateResultMessage message = CommandResponseParser.parse(packet);
            // 第二步：发送任务被接受后累计一次帧级处理量，与遥测异步统计口径一致。
            if (resultDispatcher.submitCommandResponse(config, message, packet)) {
                statistics.recordFrameProcessing(config.getTaskId(), config.getInterfaceId());
            }
        } catch (Exception exception) {
            // 第三步：单帧组装失败记录告警，后续报文继续使用同一采集接口接收。
            alarm(config, com.example.common.enums.DataAlarmType.PACKET_PARSE,
                    "包序号：" + packet.getSequenceNumber() + "；指令响应处理失败：" + exception.getMessage());
            LOGGER.error("指令响应处理失败，接口编号：{}，包序号：{}",
                    config.getInterfaceId(), packet.getSequenceNumber(), exception);
        }
    }

    /** 完成业务处理后分别提交入库和消息任务，再累计业务处理量。 */
    private void handleNormalPacket(
            CollectInterfaceRuntimeConfig config,
            PdxpParser.PdxpPacket packet,
            CollectionDataType dataType,
            CurrentExperimentTaskCache.Snapshot taskSnapshot, long receivedAtMillis) {
        com.example.common.enums.DataAlarmType stage = com.example.common.enums.DataAlarmType.PACKET_PARSE;
        // 完整设备报文的异常回退按包头BID定位设备。
        boolean localProcessing = dataType == CollectionDataType.DEVICE;
        // 每帧独立保留BID，路由匹配失败时也可记录，避免共享配置串帧。
        if (localProcessing) {
            config = config.snapshotForTask("");
            config.setDeviceBid(packet.getBid());
        }
        boolean satelliteProcessing = dataType == CollectionDataType.SATELLITE;
        if (satelliteProcessing && taskSnapshot != null && config.getTaskId() != null) {
            // 直接处理已有配置的报文时，先清除可能带入的全局任务编号。
            config = config.snapshotForTask(null);
        }
        boolean payloadParsed = false;
        // 告警组件随后报错时也不重复提交同一异常整帧。
        boolean abnormalFrameAttempted = false;
        try {
            // 第一步：按接口处理模式选择长度，再拆分数据域。
            PdxpFramingProperties.Framing framing = framingProperties.select(config.getRpcEnabled());
            boolean timed = timingLog.shouldSample(packet.getSequenceNumber());
            long payloadStart = timed ? System.nanoTime() : 0L;
            // 本地设备沿用原拆包布局，卫星按当前接口配置拆包。
            TelemetryHeaderPosition headerPosition = localProcessing ? TelemetryHeaderPosition.REAR
                    : TelemetryHeaderPosition.require(config.getTelemetryHeaderPosition());
            PdxpDataPayload payload = PdxpDataPayloadParser.parse(
                    packet.getData(), framing.getCustomDataLength(),
                    framing.getTelemetryHeaderLength(), headerPosition);
            payloadParsed = true;
            if (timed && timingLog.isEnabled()) {
                PdxpTiming.log(config.getInterfaceId(), packet.getSequenceNumber(), "数据域拆分",
                        System.nanoTime() - payloadStart);
            }
            // 第二步：业务处理器与拆帧长度均使用同一远程开关选择。
            DataProcessor processor = satelliteProcessing ? rpcProcessor : localProcessor;
            stage = satelliteProcessing
                    ? com.example.common.enums.DataAlarmType.RPC_FAILURE : com.example.common.enums.DataAlarmType.PROCESS_CONFIG;
            // JSON按包头BID定位设备页签，只解析该页签的遥测参数。
            if (localProcessing && DevicePayloadFormat.require(config.getDevicePayloadFormat())
                    == DevicePayloadFormat.JSON) {
                java.util.Map<CollectInterfaceRuntimeConfig, TelemetryMessage> messages =
                        localProcessor.processJson(config, packet, payload);
                if (messages.isEmpty()) {
                    // 无有效参数与 JSON 解析异常共用一次异常帧提交和告警。
                    throw new IllegalArgumentException("当前JSON数据域未匹配有效遥测参数");
                }
                stage = com.example.common.enums.DataAlarmType.CALIBRATION_RULE;
                // 使用命中页签的设备身份执行校准、统计和结果提交。
                java.util.Map.Entry<CollectInterfaceRuntimeConfig, TelemetryMessage> entry =
                        messages.entrySet().iterator().next();
                CollectInterfaceRuntimeConfig bound = entry.getKey();
                TelemetryMessage calibrated = calibrationProcessingService.process(bound, entry.getValue());
                statistics.recordWildValue(bound, calibrated.getTelemetriesMap().values().stream()
                        .filter(telemetry -> telemetry.getIsWildValue()).count());
                if (resultDispatcher.submit(bound, calibrated, packet)) {
                    statistics.recordFrameProcessing(config.getTaskId(), config.getInterfaceId());
                }
                return;
            }
            // 单选和多选原码统一按包头BID绑定设备身份和解析计划。
            if (localProcessing) {
                if (config.getPdxpDeviceRoutes() == null) {
                    throw new IllegalArgumentException("设备原码协议缺少BID页签配置");
                }
                config = config.getPdxpDeviceRoutes().byBid(packet.getBid()).bind(config);
            }
            Optional<TelemetryMessage> processedMessage =
                    processor.process(config, packet, payload);
            if (!processedMessage.isPresent()) {
                // 本地没有解析结果时只保存异常整帧，RPC没有结果时保持不入库。
                if (localProcessing) {
                    abnormalFrameAttempted = true;
                    submitDeviceFailureFrame(config, packet, receivedAtMillis, "未生成有效遥测结果");
                }
                alarm(config, stage, "包序号：" + packet.getSequenceNumber() + "；未生成有效遥测结果，不写参数、不发送遥测消息");
                LOGGER.info("遥测消息转换失败，不写参数、不发送遥测消息，接口编号：{}，包序号：{}",
                        config.getInterfaceId(), packet.getSequenceNumber());
                return;
            }

            TelemetryMessage telemetryMessage = processedMessage.get();
            if (satelliteProcessing && taskSnapshot != null) {
                // 使用远程结果中的卫星代号统一设置入库配置和遥测消息头的任务编号。
                String satelliteCode = telemetryMessage.getSatCode().trim();
                String taskId = taskSnapshot.findSatelliteTaskId(satelliteCode);
                if (taskId == null) {
                    // 无归属时记录告警，仍继续校准和发送本帧。
                    alarm(config, DataAlarmType.SATELLITE_TASK_UNMATCHED,
                            "卫星代号：" + (satelliteCode.isEmpty() ? "缺失" : satelliteCode)
                                    + "；包序号：" + packet.getSequenceNumber()
                                    + "；未找到运行中任务，遥测以空任务编号发送");
                }
                config = config.snapshotForTask(taskId);
                telemetryMessage = telemetryMessage.toBuilder()
                        .setProtoHead(telemetryMessage.getProtoHead().toBuilder()
                                .setTaskId(taskId == null ? "" : taskId))
                        .build();
            }
            // 本地及远程结果保留参数状态，范围越限不写入或恢复告警管理记录。
            stage = com.example.common.enums.DataAlarmType.CALIBRATION_RULE;
            // 第三步：按每个遥测参数携带的校准公式执行野值检测。
            long calibrationStart = timed ? System.nanoTime() : 0L;
            telemetryMessage = calibrationProcessingService.process(
                    config, telemetryMessage);
            if (timed && timingLog.isEnabled()) {
                PdxpTiming.log(config.getInterfaceId(), packet.getSequenceNumber(), "校准",
                        System.nanoTime() - calibrationStart);
            }
            // 第四步：校准完成后按最终保留参数统计真实野值数量。
            statistics.recordWildValue(config, telemetryMessage
                    .getTelemetriesMap().values().stream()
                    .filter(telemetry -> telemetry.getIsWildValue())
                    .count());
            // 第五步：两个结果任务独立提交，处理线程不等待外部服务响应。
            long dispatchStart = timed ? System.nanoTime() : 0L;
            boolean accepted = resultDispatcher.submit(config, telemetryMessage, packet);
            if (timed && timingLog.isEnabled()) {
                PdxpTiming.log(config.getInterfaceId(), packet.getSequenceNumber(), "结果提交",
                        System.nanoTime() - dispatchStart);
            }
            if (!accepted) {
                // 提交失败已有独立告警，部分被接受的任务继续执行，当前帧不累计成功处理量。
                return;
            }
            // 第六步：业务处理完成且两个任务均被接受后累计一次，不代表外部写入成功。
            statistics.recordFrameProcessing(
                    config.getTaskId(), config.getInterfaceId());
        } catch (Exception exception) {
            // 数据域拆分和参数解包失败都保留完整设备报文，校准告警沿用业务处理路径。
            String reason = "包序号：" + packet.getSequenceNumber() + "；" + exception.getMessage();
            if (localProcessing && !abnormalFrameAttempted
                    && (!payloadParsed || stage == DataAlarmType.PROCESS_CONFIG)) {
                submitDeviceFailureFrame(config, packet, receivedAtMillis, reason);
            }
            // 校准层已记录具体参数时不重复生成接口级告警。
            if (!payloadParsed) {
                // 设备已提交异常帧，这里只记录数据域拆分告警。
                if (localProcessing) {
                    alarm(config, DataAlarmType.PACKET_PARSE, "数据域拆分失败，" + reason);
                } else {
                    reportParseFailure(config, packet.getRawPacket(), receivedAtMillis, "数据域拆分失败，" + reason);
                }
            } else if (!(exception instanceof com.example.dataprocess.exception.RecordedDataAlarmException)) {
                alarm(config, stage, "包序号：" + packet.getSequenceNumber() + "；当前帧处理失败：" + exception.getMessage());
            }
            LOGGER.error("正常PDXP帧后续处理失败，接口编号：{}，包序号：{}",
                    config.getInterfaceId(), packet.getSequenceNumber(), exception);
        } finally {
            // 完整卫星帧只累计一次采集量，未匹配的帧计入无任务归属。
            if (satelliteProcessing) {
                statistics.recordCollection(config);
            }
        }
    }

    /** 原码和 JSON 共用设备异常帧入口，提交失败时保留原始解析告警。 */
    private void submitDeviceFailureFrame(CollectInterfaceRuntimeConfig config, PdxpParser.PdxpPacket packet,
            long receivedAtMillis, String reason) {
        try {
            resultDispatcher.submitDeviceFailureFrame(config, packet, receivedAtMillis, reason);
        } catch (RuntimeException exception) {
            LOGGER.error("设备异常帧任务提交失败，接口编号：{}，包序号：{}",
                    config.getInterfaceId(), packet.getSequenceNumber(), exception);
        }
    }

}
