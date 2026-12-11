package com.example.dataprocess.collection;

import com.example.common.enums.CollectionDataType;
import com.example.dataprocess.collection.receive.CollectInterfaceReceiver;
import com.example.dataprocess.collection.receive.TcpInterfaceReceiver;
import com.example.dataprocess.collection.receive.UdpInterfaceReceiver;
import com.example.dataprocess.config.UdpReceiveProperties;
import com.example.dataprocess.entity.CollectInterfaceRuntimeConfig;
import com.example.dataprocess.entity.CalibrationChannelRuntimeConfig;
import com.example.dataprocess.entity.PdxpFrameSource;
import com.example.dataprocess.mapper.TelemetryCodeMappingMapper;
import com.example.dataprocess.protocol.rpc.PdxpProtocolField;
import com.example.dataprocess.protocol.rpc.PdxpDecodePlan;
import com.example.dataprocess.protocol.rpc.PdxpDeviceRoutes;
import com.example.common.enums.DevicePayloadFormat;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.example.dataprocess.mapper.CollectInterfaceRuntimeMapper;
import com.example.dataprocess.processing.handler.ProtocolHandlerRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.context.event.EventListener;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;

/** 根据数据库配置动态启动和停止采集接口。 */
@Component
public class CollectInterfaceManager implements DisposableBean {
    /** 同一批本地接口共用已编译公式，不在接收线程查库。 */
    @Autowired
    private FormulaRuntimeLoader formulaRuntimeLoader;
    /** 告警组件采用独立注入，复用已有离线构造入口。 */
    @org.springframework.beans.factory.annotation.Autowired
    private com.example.dataprocess.alarm.DataAlarmRecorder alarmRecorder;

    /** 提交异常上下文，采集线程不直接写数据库。 */
    private void alarm(com.example.dataprocess.entity.CollectInterfaceRuntimeConfig config,
            com.example.common.enums.DataAlarmType type, String detail) {
        if (alarmRecorder != null) { alarmRecorder.record(config, type, detail); }
    }


    /** 接口管理日志。 */
    private static final Logger LOGGER = LoggerFactory.getLogger(
            CollectInterfaceManager.class);
    /** UDP传输方式的数据库枚举值。 */
    private static final int TRANSFER_TYPE_UDP = 1;
    /** TCP传输方式的数据库枚举值。 */
    private static final int TRANSFER_TYPE_TCP = 2;
    /** 接口运行配置数据访问组件。 */
    private final CollectInterfaceRuntimeMapper runtimeMapper;
    /** 采集接口内存统计组件。 */
    private final CollectInterfaceStatistics statistics;
    /** 网络数据采集线程池。 */
    private final ThreadPoolExecutor collectExecutor;
    /** 协议处理器注册表。 */
    private final ProtocolHandlerRegistry protocolHandlerRegistry;
    /** UDP接收配置，直接构造时沿用默认值。 */
    private UdpReceiveProperties udpReceiveProperties = new UdpReceiveProperties();
    /** 当前任务校准通道配置加载组件。 */
    private final CalibrationRuntimeConfigManager calibrationConfigManager;
    /** 当前已经启动的接口。 */
    private final Map<Long, RunningInterface> runningInterfaces =
            new HashMap<Long, RunningInterface>();
    /** 数据处理服务是否正在停止。 */
    private volatile boolean stopping;

    /** 提交采集任务前使用的目录加载器。 */
    private BaselineSatelliteDirectory satelliteDirectory;
    /** 启动采集接口时加载PDXP设备身份和解析字段。 */
    private TelemetryCodeMappingMapper telemetryMappingMapper;
    /** 读取协议配置中的设备卫星主键。 */
    private ObjectMapper objectMapper;

    @Autowired
    public void setTelemetryMappingMapper(TelemetryCodeMappingMapper mapper) {
        this.telemetryMappingMapper = mapper;
    }

    @Autowired
    public void setObjectMapper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** 注入目录加载器，保留已有离线直接构造入口。 */
    @Autowired
    public void setSatelliteDirectory(BaselineSatelliteDirectory satelliteDirectory) {
        this.satelliteDirectory = satelliteDirectory;
    }

    /** 注入采集服务统一使用的UDP接收配置。 */
    @Autowired
    public void setUdpReceiveProperties(UdpReceiveProperties udpReceiveProperties) {
        this.udpReceiveProperties = udpReceiveProperties;
    }

    public CollectInterfaceManager(
            CollectInterfaceRuntimeMapper runtimeMapper,
            CollectInterfaceStatistics statistics,
            @Qualifier("dataCollectExecutor")
            ThreadPoolExecutor collectExecutor,
            ProtocolHandlerRegistry protocolHandlerRegistry,
            CalibrationRuntimeConfigManager calibrationConfigManager) {
        this.runtimeMapper = runtimeMapper;
        this.statistics = statistics;
        this.collectExecutor = collectExecutor;
        this.protocolHandlerRegistry = protocolHandlerRegistry;
        this.calibrationConfigManager = calibrationConfigManager;
    }

    /** 数据处理服务启动完成后自动恢复全部启用采集接口。 */
    @EventListener(ApplicationReadyEvent.class)
    public synchronized void startEnabledInterfacesAfterStartup() {
        if (stopping) {
            return;
        }
        List<CollectInterfaceRuntimeConfig> enabledConfigs = new ArrayList<CollectInterfaceRuntimeConfig>();
        try {
            // 第一步：从数据库读取全部启用且未删除的接口运行配置。
            enabledConfigs =
                    runtimeMapper.findAllEnabledInterfaces();
            // 第二步：接口启动前按全局配置加载有效校准通道配置。
            attachCalibrationConfigs(enabledConfigs);
            // 第三步：逐个提交接收任务，单个接口失败不会阻断其他接口启动。
            synchronizeRunningInterfaces(enabledConfigs);
            LOGGER.info("数据处理服务启动后采集接口恢复完成，启用接口数量：{}",
                    enabledConfigs.size());
        } catch (Exception exception) {
            for (CollectInterfaceRuntimeConfig config : enabledConfigs) {
                alarm(config, com.example.common.enums.DataAlarmType.INTERFACE_START,
                        "启动配置加载失败，采集接口尚未恢复：" + exception.getMessage());
            }
            // 数据库整体查询失败时保留服务进程，等待后续管理服务再次同步。
            LOGGER.error("数据处理服务启动后恢复采集接口失败，原因：{}",
                    exception.getMessage(), exception);
        }
    }

    /** 按Admin通知的完整接口主键列表同步当前运行接口。 */
    public synchronized List<Long> syncInterfaces(List<Long> interfaceIds) {
        if (stopping) {
            throw new IllegalStateException("数据处理服务正在停止，不能同步采集接口");
        }
        // 第一步：去除空主键和重复主键，得到Admin要求运行的完整列表。
        List<Long> normalizedIds = normalizeInterfaceIds(interfaceIds);
        // 第二步：空列表表示停止全部接口，不执行无意义的数据库IN查询。
        List<CollectInterfaceRuntimeConfig> configs = normalizedIds.isEmpty()
                ? new ArrayList<CollectInterfaceRuntimeConfig>()
                : runtimeMapper.findEnabledInterfacesByIds(normalizedIds);
        // 第三步：接口同步前按全局配置刷新有效校准通道配置。
        attachCalibrationConfigs(configs);
        // 第四步：按数据库实际配置启动、更新和停止接口。
        synchronizeRunningInterfaces(configs);
        LOGGER.info("采集接口同步完成，通知数量：{}，实际启用数量：{}",
                normalizedIds.size(), configs.size());
        List<Long> runningIds = new ArrayList<Long>();
        for (Map.Entry<Long, RunningInterface> entry : runningInterfaces.entrySet()) {
            if (!entry.getValue().future.isDone()) { runningIds.add(entry.getKey()); }
        }
        java.util.Collections.sort(runningIds);
        return runningIds;
    }

    /** 加载全局有效校准通道，全部接口共用配置快照。 */
    private void attachCalibrationConfigs(
            List<CollectInterfaceRuntimeConfig> configs) {
        if (configs == null || configs.isEmpty()) {
            return;
        }
        // 第一步：所有接口复用全局有效校准配置，不再校验任务编号。
        Map<String, CalibrationChannelRuntimeConfig> calibrationConfigs = calibrationConfigManager.load(null);
        for (CollectInterfaceRuntimeConfig config : configs) {
            // 第二步：指令响应沿用独立承载校验，遥测接口共享校准快照。
            if (CollectionDataType.require(config.getRpcEnabled()) == CollectionDataType.COMMAND_RESPONSE) {
                if (!Integer.valueOf(TRANSFER_TYPE_UDP).equals(config.getTransferType())
                        || !Integer.valueOf(2).equals(config.getTransferProtocol())) {
                    throw new IllegalArgumentException("指令响应采集必须使用UDP和PDXP");
                }
                continue;
            }
            config.setCalibrationConfigMap(calibrationConfigs);
        }
        // 第三步：按设备加载解析配置，处理线程不逐帧查询参数表。
        attachPdxpFields(configs);
    }

    /** 每批同步仅为PDXP本地处理加载设备身份和解析字段。 */
    private void attachPdxpFields(List<CollectInterfaceRuntimeConfig> configs) {
        // 本批第一次遇到本地PDXP接口才读取公式，其他协议不依赖公式表。
        Map<String, com.example.common.formula.LuaFormulaEngine.Compiled> formulas = null;
        Map<Long, List<PdxpProtocolField>> fieldsByDevice = new HashMap<>();
        Map<Long, PdxpFrameSource> sourceByDevice = new HashMap<>();
        for (CollectInterfaceRuntimeConfig config : configs) {
            if (!Integer.valueOf(2).equals(config.getTransferProtocol())) {
                continue;
            }
            // 卫星与指令响应都无需加载本地设备参数，切换类型时清理旧快照。
            if (CollectionDataType.require(config.getRpcEnabled())
                    != CollectionDataType.DEVICE) {
                config.setDeviceSatelliteId(null);
                config.setDeviceSatelliteName(null);
                config.setPdxpDecodePlan(PdxpDecodePlan.EMPTY);
                continue;
            }
            // 单选旧协议沿用原路由，多选协议按报文定位设备。
            JsonNode protocol = readPdxpProtocol(config.getProtocolConfigParams());
            JsonNode selected = protocol.get("deviceSatelliteIds");
            boolean json = DevicePayloadFormat.require(config.getDevicePayloadFormat()) == DevicePayloadFormat.JSON;
            if (formulas == null && !json) {
                formulas = formulaRuntimeLoader == null ? java.util.Collections.emptyMap()
                        : formulaRuntimeLoader.load();
            }
            if (selected != null || json) {
                // 存量和直接维护的协议配置也在启动时校验结构。
                if (selected != null && !selected.isArray()) {
                    throw new IllegalArgumentException("PDXP协议的设备主键列表必须为数组");
                }
                List<PdxpDeviceRoutes.Sheet> sheets = new ArrayList<>();
                Iterable<JsonNode> ids = selected == null
                        ? java.util.Collections.singletonList(protocol.path("deviceSatelliteId")) : selected;
                // 复用本批已查询的设备与参数配置，启动后每帧只读内存。
                for (JsonNode id : ids) {
                    long deviceId = id.asLong();
                    PdxpFrameSource source = sourceByDevice.computeIfAbsent(deviceId,
                            key -> telemetryMappingMapper.findFrameSourceByDeviceId(config.getTaskId(), key));
                    List<PdxpProtocolField> fields = fieldsByDevice.computeIfAbsent(deviceId,
                            key -> telemetryMappingMapper.findPdxpFieldsByDeviceId(config.getTaskId(), key));
                    if (source == null || fields == null || fields.isEmpty()) {
                        throw new IllegalArgumentException("PDXP协议关联的设备不存在或没有有效参数：" + deviceId);
                    }
                    sheets.add(new PdxpDeviceRoutes.Sheet(deviceId, source.getName(), source.getCode(),
                            fields, json ? PdxpDecodePlan.EMPTY : PdxpDecodePlan.prepare(fields, formulas)));
                }
                config.setPdxpDeviceRoutes(new PdxpDeviceRoutes(sheets, json, protocol.get("jsonTimeFormats")));
                continue;
            }
            Long deviceId = protocol.path("deviceSatelliteId").asLong();
            if (deviceId == null || deviceId <= 0) {
                throw new IllegalArgumentException("PDXP协议配置缺少设备卫星主键");
            }
            PdxpFrameSource source = sourceByDevice.computeIfAbsent(deviceId,
                    id -> telemetryMappingMapper.findFrameSourceByDeviceId(config.getTaskId(), id));
            if (source == null) {
                throw new IllegalArgumentException("PDXP协议关联的设备卫星不存在：" + deviceId);
            }
            config.setDeviceSatelliteId(deviceId);
            // 迁移后的设备名称和BID分开保存，旧运行链路继续使用完整身份。
            config.setDeviceSatelliteName(PdxpDeviceRoutes.fullName(source.getName(), source.getCode()));
            // 本地处理加载按位宽解析的参数快照，处理线程不再查询参数表。
            List<PdxpProtocolField> fields = fieldsByDevice.computeIfAbsent(deviceId,
                    id -> telemetryMappingMapper.findPdxpFieldsByDeviceId(config.getTaskId(), id));
            if (fields.isEmpty()) {
                throw new IllegalArgumentException("PDXP协议关联的设备没有有效参数：" + deviceId);
            }
            // 字段排序、位偏移及公式参数随同一次接口加载准备完成。
            config.setPdxpDecodePlan(PdxpDecodePlan.prepare(fields, formulas));
        }
    }

    /** 读取当前接口绑定的协议配置。 */
    private JsonNode readPdxpProtocol(String configParams) {
        try {
            JsonNode root = objectMapper.readTree(configParams);
            if (root == null || !root.isObject()) {
                throw new IllegalArgumentException("PDXP协议配置必须为对象");
            }
            return root;
        } catch (Exception exception) {
            throw new IllegalArgumentException("PDXP协议动态参数格式不正确", exception);
        }
    }

    /** 清理Admin通知列表中的空值和重复值。 */
    private List<Long> normalizeInterfaceIds(List<Long> interfaceIds) {
        if (interfaceIds == null || interfaceIds.isEmpty()) {
            return new ArrayList<Long>();
        }
        LinkedHashSet<Long> normalizedIds = new LinkedHashSet<Long>();
        for (Long interfaceId : interfaceIds) {
            if (interfaceId != null) {
                normalizedIds.add(interfaceId);
            }
        }
        return new ArrayList<Long>(normalizedIds);
    }

    /** 根据数据库结果同步当前运行接口集合。 */
    private synchronized void synchronizeRunningInterfaces(
            List<CollectInterfaceRuntimeConfig> enabledConfigs) {
        Set<Long> enabledIds = new HashSet<Long>();
        for (CollectInterfaceRuntimeConfig config : enabledConfigs) {
            enabledIds.add(config.getInterfaceId());
            startOrRestart(config);
        }

        // 数据库中已禁用、删除或未出现在通知列表中的接口需要停止。
        Set<Long> currentIds = new HashSet<Long>(runningInterfaces.keySet());
        for (Long interfaceId : currentIds) {
            if (!enabledIds.contains(interfaceId)) {
                stopInterface(interfaceId, "接口已禁用或配置已移除");
            }
        }
    }

    /** 只有解扰字段变化时继续使用现有卫星采集连接。 */
    private boolean onlyDescrambleChanged(
            CollectInterfaceRuntimeConfig current, CollectInterfaceRuntimeConfig next) {
        if (!Integer.valueOf(CollectionDataType.SATELLITE.getCode()).equals(next.getRpcEnabled())
                || objectMapper == null) {
            return false;
        }
        try {
            // 对比快照时去掉可热更新的解扰配置，其他字段继续走原有重启规则。
            CollectInterfaceRuntimeConfig previous = current.snapshotForTask(current.getTaskId());
            CollectInterfaceRuntimeConfig updated = next.snapshotForTask(next.getTaskId());
            previous.setProtocolConfigParams(null);
            updated.setProtocolConfigParams(null);
            return previous.hasSameRuntimeSettings(updated)
                    && withoutDescramble(current.getProtocolConfigParams())
                            .equals(withoutDescramble(next.getProtocolConfigParams()));
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            return false;
        }
    }

    /** 为运行配置比较移除解扰项，保留其余协议内容。 */
    private JsonNode withoutDescramble(String params)
            throws com.fasterxml.jackson.core.JsonProcessingException {
        JsonNode config = params == null || params.trim().isEmpty()
                ? objectMapper.createObjectNode() : objectMapper.readTree(params);
        if (config instanceof ObjectNode && config.path("fields") instanceof ArrayNode) {
            ArrayNode fields = (ArrayNode) config.path("fields");
            for (int index = fields.size() - 1; index >= 0; index--) {
                if ("descramble".equals(fields.get(index).path("field").asText())) {
                    fields.remove(index);
                }
            }
            if (fields.isEmpty()) {
                ((ObjectNode) config).remove("fields");
            }
        }
        return config;
    }

    /** 启动新接口，关键运行配置变化时先停止再重新启动。 */
    private void startOrRestart(CollectInterfaceRuntimeConfig config) {
        RunningInterface current = runningInterfaces.get(config.getInterfaceId());
        if (current != null
                && (current.getConfig().hasSameRuntimeSettings(config)
                || onlyDescrambleChanged(current.getConfig(), config))) {
            // 发布新协议参数，后续帧读取新解扰值，正在处理的帧保留原快照。
            current.getConfig().setProtocolConfigParams(config.getProtocolConfigParams());
            // 监听参数未变化时直接替换校准Map和规则开关，避免重启网络监听。
            current.getConfig().setCalibrationConfigMap(
                    config.getCalibrationConfigMap());
            current.getConfig().setParameterRangeCheckEnabled(
                    config.getParameterRangeCheckEnabled());
            // 已有接口复用启动时的基线目录，其他接口启停不触发重复远程查询。
            current.getConfig().setDeviceSatelliteId(config.getDeviceSatelliteId());
            current.getConfig().setDeviceSatelliteName(config.getDeviceSatelliteName());
            // 单次发布完整解码快照，已经开始处理的帧继续使用读到的版本。
            current.getConfig().setPdxpDecodePlan(config.getPdxpDecodePlan());
            current.getConfig().setPdxpDeviceRoutes(config.getPdxpDeviceRoutes());
            return;
        }
        // 只有新启动或运行配置变化的接口才查询基线，查询失败仍沿用容错规则。
        if (satelliteDirectory != null) {
            config.setBaselineSatellites(satelliteDirectory.load(config));
        }
        if (current != null) {
            stopInterface(config.getInterfaceId(), "接口运行配置发生变化");
        }

        CollectInterfaceReceiver receiver = null;
        try {
            // 第一步：本管理器只根据传输方式创建UDP或TCP接收任务。
            Integer transferType = config.getTransferType();
            if (transferType == null) {
                throw new IllegalArgumentException("采集接口没有配置传输方式");
            }
            switch (transferType) {
                case TRANSFER_TYPE_UDP:
                    // UDP接收器内部完成端口绑定和协议会话组装。
                    receiver = UdpInterfaceReceiver.create(
                            config, protocolHandlerRegistry,
                            udpReceiveProperties.getReceiveBufferBytes());
                    break;
                case TRANSFER_TYPE_TCP:
                    // TCP接收器内部完成端口绑定和协议会话组装。
                    receiver = TcpInterfaceReceiver.create(
                            config, protocolHandlerRegistry);
                    break;
                default:
                    throw new IllegalArgumentException(
                            "暂不支持的采集传输方式：" + transferType);
            }

            // 第二步：这里是进入采集线程的切换点，由采集线程池调用receiver.run()。
            // submit立即返回Future任务句柄，Admin请求线程不会进入长期阻塞的网络接收循环。
            if (receiver instanceof UdpInterfaceReceiver) {
                ((UdpInterfaceReceiver) receiver).setAlarmRecorder(alarmRecorder);
            } else if (receiver instanceof TcpInterfaceReceiver) {
                ((TcpInterfaceReceiver) receiver).setAlarmRecorder(alarmRecorder);
            }
            Future<?> future = collectExecutor.submit(receiver);
            // 第三步：保存接口配置、接收任务和Future，供配置变更和停止接口使用。
            runningInterfaces.put(
                    config.getInterfaceId(),
                    new RunningInterface(config, receiver, future));
            if (alarmRecorder != null) {
                alarmRecorder.recover(config, com.example.common.enums.DataAlarmType.INTERFACE_START, null, null);
                alarmRecorder.recover(config, com.example.common.enums.DataAlarmType.INTERFACE_STOP, null, null);
            }
            LOGGER.info("采集接口已启动，接口编号：{}，传输方式：{}，传输协议：{}，地址：{}，端口：{}，组播地址：{}",
                    config.getInterfaceId(), config.getTransferType(),
                    config.getTransferProtocol(), config.getHost(), config.getPort(),
                    config.getMulticastIp());
        } catch (RejectedExecutionException exception) {
            // 接收任务未进入线程池时立即释放已经绑定的网络端口。
            stopCreatedReceiver(receiver);
            alarm(config, com.example.common.enums.DataAlarmType.INTERFACE_START, "采集线程池容量不足，接口未启动");
            LOGGER.error("采集线程池容量不足，接口编号：{}",
                    config.getInterfaceId(), exception);
        } catch (Exception exception) {
            // 启动中途失败时释放已经创建的接收器，避免端口残留占用。
            stopCreatedReceiver(receiver);
            alarm(config, com.example.common.enums.DataAlarmType.INTERFACE_START, "接口启动失败：" + exception.getMessage());
            LOGGER.error("采集接口启动失败，接口编号：{}",
                    config.getInterfaceId(), exception);
        }
    }

    /** 停止尚未登记到运行集合中的接收器。 */
    private void stopCreatedReceiver(CollectInterfaceReceiver receiver) {
        // 接收器尚未创建时无需执行清理。
        if (receiver != null) {
            receiver.stop();
        }
    }

    /** 停止指定接口并释放网络端口。 */
    private void stopInterface(Long interfaceId, String reason) {
        RunningInterface runningInterface = runningInterfaces.remove(interfaceId);
        if (runningInterface == null) {
            return;
        }
        // 先关闭接收器解除网络阻塞，再取消线程池中的接收任务。
        runningInterface.stop();
        LOGGER.info("采集接口已停止，接口编号：{}，原因：{}", interfaceId, reason);
    }

    /** 应用关闭时停止全部运行接口并最后回写统计。 */
    @Override
    public synchronized void destroy() {
        stopping = true;
        Set<Long> interfaceIds = new HashSet<Long>(runningInterfaces.keySet());
        for (Long interfaceId : interfaceIds) {
            stopInterface(interfaceId, "数据处理服务正在关闭");
        }
        statistics.flush();
    }

    /** 一个已经启动的采集接口运行句柄。 */
    private static final class RunningInterface {

        /** 启动时的接口配置快照。 */
        private final CollectInterfaceRuntimeConfig config;
        /** 负责该接口收包的任务。 */
        private final CollectInterfaceReceiver receiver;
        /** 采集线程池任务句柄。 */
        private final Future<?> future;

        private RunningInterface(
                CollectInterfaceRuntimeConfig config,
                CollectInterfaceReceiver receiver,
                Future<?> future) {
            this.config = config;
            this.receiver = receiver;
            this.future = future;
        }

        private CollectInterfaceRuntimeConfig getConfig() {
            return config;
        }

        /** 停止接收任务。 */
        private void stop() {
            receiver.stop();
            future.cancel(true);
        }
    }
}
