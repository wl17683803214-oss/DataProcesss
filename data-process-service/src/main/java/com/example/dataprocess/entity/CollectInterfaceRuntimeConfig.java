package com.example.dataprocess.entity;

import com.example.common.formula.LuaFormulaEngine;
import com.example.dataprocess.protocol.rpc.PdxpDecodePlan;
import com.example.dataprocess.protocol.rpc.PdxpDeviceRoutes;
import com.example.dataprocess.protocol.rpc.PdxpProtocolField;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** 数据处理服务运行采集接口所需的配置快照。 */
public class CollectInterfaceRuntimeConfig {
    /** 当前独立帧快照的设备业务标识，不写入共享接口配置。 */
    private String deviceBid;
    /** 读取本帧可靠解析出的业务标识。 */
    public String getDeviceBid() { return deviceBid; }
    /** 设置独立帧的业务标识。 */
    public void setDeviceBid(String value) { deviceBid = value; }
    /** 同一次接口同步整体发布字段布局和公式，处理线程每帧只读取一次。 */
    private volatile PdxpDecodePlan pdxpDecodePlan = PdxpDecodePlan.EMPTY;
    /** 多页签设备和JSON参数的只读运行快照。 */
    private volatile PdxpDeviceRoutes pdxpDeviceRoutes;

    /** 读取本帧可使用的设备路由。 */
    public PdxpDeviceRoutes getPdxpDeviceRoutes() {
        return pdxpDeviceRoutes;
    }

    /** 原子发布刷新完成的设备路由。 */
    public void setPdxpDeviceRoutes(PdxpDeviceRoutes pdxpDeviceRoutes) {
        this.pdxpDeviceRoutes = pdxpDeviceRoutes;
    }

    public PdxpDecodePlan getPdxpDecodePlan() { return pdxpDecodePlan; }

    public void setPdxpDecodePlan(PdxpDecodePlan plan) {
        this.pdxpDecodePlan = plan;
    }

    /** 获取当前公式快照。 */
    public Map<String, LuaFormulaEngine.Compiled> getFormulaScripts() {
        return pdxpDecodePlan.getFormulas();
    }

    /** 保留独立构造调用入口，新脚本与原字段重新准备后整体发布。 */
    public void setFormulaScripts(Map<String, LuaFormulaEngine.Compiled> scripts) {
        pdxpDecodePlan = PdxpDecodePlan.prepare(pdxpDecodePlan.getSourceFields(), scripts);
    }
    /** 接收速率上限，空值表示不限速。 */
    private java.math.BigDecimal receiveRateLimit;
    /** 接收速率单位，使用英文单位编码保存。 */
    private String receiveRateLimitUnit;

    /** 获取接收速率上限。 */
    public java.math.BigDecimal getReceiveRateLimit() { return receiveRateLimit; }
    /** 设置接收速率上限。 */
    public void setReceiveRateLimit(java.math.BigDecimal value) { receiveRateLimit = value; }
    /** 获取接收速率单位。 */
    public String getReceiveRateLimitUnit() { return receiveRateLimitUnit; }
    /** 设置接收速率单位。 */
    public void setReceiveRateLimitUnit(String value) { receiveRateLimitUnit = value; }


    /** 同一次接口启动只记录第一条处理完成日志，并发处理时原子判断。 */
    private AtomicBoolean pdxpProcessingLogged = new AtomicBoolean();

    /** 已运行接口复用当前对象，重新启动创建新对象并重新允许首帧日志。 */
    public boolean markFirstPdxpProcessingLog() {
        return pdxpProcessingLogged.compareAndSet(false, true);
    }

    /** 采集接口主键。 */
    private Long interfaceId;
    /** 采集接口名称。 */
    private String interfaceName;
    /** 当前帧或文件固定的任务编号，不属于采集接口配置。 */
    private String taskId;
    /** 采集接口本机监听地址。 */
    private String host;
    /** 采集接口本机监听端口。 */
    private Integer port;
    /** UDP组播地址，为空时按单播接收。 */
    private String multicastIp;
    /** 传输方式：1UDP、2TCP、3HTTP。 */
    private Integer transferType;
    /** 传输协议：1JSON、2PDXP、3FEP。 */
    private Integer transferProtocol;
    /** 采集数据类型：0设备、1卫星、2指令响应。 */
    private Integer rpcEnabled;

    /** 设备PDXP数据域格式，默认原码。 */
    private String devicePayloadFormat;

    /** 卫星遥测帧头位置编码，0在后，1在前。 */
    private Integer telemetryHeaderPosition;
    /** 关联协议配置主键。 */
    private Long protocolConfigId;
    /** 参数值范围检查是否开启：0关闭、1开启。 */
    private volatile Integer parameterRangeCheckEnabled;

    /** 协议动态配置参数。 */
    private volatile String protocolConfigParams;
    /** PDXP本地处理关联的设备卫星主键；RPC运行时不设置此值。 */
    private volatile Long deviceSatelliteId;
    /** 导入工作表对应的设备卫星名称。 */
    private volatile String deviceSatelliteName;
    public Long getDeviceSatelliteId() { return deviceSatelliteId; }
    public void setDeviceSatelliteId(Long deviceSatelliteId) { this.deviceSatelliteId = deviceSatelliteId; }
    public String getDeviceSatelliteName() { return deviceSatelliteName; }
    public void setDeviceSatelliteName(String name) { this.deviceSatelliteName = name; }
    public List<PdxpProtocolField> getPdxpFields() { return pdxpDecodePlan.getSourceFields(); }

    /** 离线构造字段时复用正常的解码准备规则。 */
    public void setPdxpFields(List<PdxpProtocolField> fields) {
        pdxpDecodePlan = PdxpDecodePlan.prepare(fields, pdxpDecodePlan.getFormulas());
    }
    /** 提交采集任务前加载的卫星名称快照，按卫星编码索引。 */
    private volatile Map<String, BaselineSatelliteInfo> baselineSatellites = Collections.emptyMap();

    /** 获取采集和处理线程共用的只读目录。 */
    public Map<String, BaselineSatelliteInfo> getBaselineSatellites() {
        return baselineSatellites;
    }

    /** 原子替换快照，避免跨线程读取正在修改的目录。 */
    public void setBaselineSatellites(Map<String, BaselineSatelliteInfo> satellites) {
        baselineSatellites = satellites == null ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(satellites));
    }
    /** 当前任务按校准公式索引的有效校准通道配置。 */
    private volatile Map<String, CalibrationChannelRuntimeConfig>
            calibrationConfigMap = Collections.emptyMap();

    public Long getInterfaceId() {
        return interfaceId;
    }

    public void setInterfaceId(Long interfaceId) {
        this.interfaceId = interfaceId;
    }

    public String getInterfaceName() {
        return interfaceName;
    }

    public void setInterfaceName(String interfaceName) {
        this.interfaceName = interfaceName;
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public Integer getPort() {
        return port;
    }

    public void setPort(Integer port) {
        this.port = port;
    }

    public String getMulticastIp() {
        return multicastIp;
    }

    public void setMulticastIp(String multicastIp) {
        this.multicastIp = multicastIp;
    }

    public Integer getTransferType() {
        return transferType;
    }

    public void setTransferType(Integer transferType) {
        this.transferType = transferType;
    }

    public Integer getTransferProtocol() {
        return transferProtocol;
    }

    public void setTransferProtocol(Integer transferProtocol) {
        this.transferProtocol = transferProtocol;
    }

    /** 读取卫星遥测帧头位置编码。 */
    public Integer getTelemetryHeaderPosition() {
        return telemetryHeaderPosition;
    }

    /** 设置卫星遥测帧头位置编码。 */
    public void setTelemetryHeaderPosition(Integer telemetryHeaderPosition) {
        this.telemetryHeaderPosition = telemetryHeaderPosition;
    }

    /** 获取设备数据域格式。 */
    public String getDevicePayloadFormat() {
        return devicePayloadFormat;
    }

    /** 设置设备数据域格式。 */
    public void setDevicePayloadFormat(String devicePayloadFormat) {
        this.devicePayloadFormat = devicePayloadFormat;
    }

    public Integer getRpcEnabled() {
        return rpcEnabled;
    }

    public void setRpcEnabled(Integer rpcEnabled) {
        this.rpcEnabled = rpcEnabled;
    }

    public Long getProtocolConfigId() {
        return protocolConfigId;
    }

    public void setProtocolConfigId(Long protocolConfigId) {
        this.protocolConfigId = protocolConfigId;
    }

    public Integer getParameterRangeCheckEnabled() {
        return parameterRangeCheckEnabled;
    }

    public void setParameterRangeCheckEnabled(
            Integer parameterRangeCheckEnabled) {
        this.parameterRangeCheckEnabled = parameterRangeCheckEnabled;
    }

    public String getProtocolConfigParams() {
        return protocolConfigParams;
    }

    public void setProtocolConfigParams(String protocolConfigParams) {
        this.protocolConfigParams = protocolConfigParams;
    }

    public Map<String, CalibrationChannelRuntimeConfig> getCalibrationConfigMap() {
        return calibrationConfigMap;
    }

    /** 原子替换当前接口使用的只读校准配置快照。 */
    public void setCalibrationConfigMap(
            Map<String, CalibrationChannelRuntimeConfig> calibrationConfigMap) {
        this.calibrationConfigMap = calibrationConfigMap == null
                ? Collections.emptyMap() : calibrationConfigMap;
    }

    /** 采集时固定任务和配置快照，异步处理全程沿用该归属。 */
    public CollectInterfaceRuntimeConfig snapshotForTask(String currentTaskId) {
        // 第一步：复制轻量字段，共享只读解析、校准及卫星目录快照。
        CollectInterfaceRuntimeConfig copy = new CollectInterfaceRuntimeConfig();
        copy.interfaceId = interfaceId;
        copy.deviceBid = deviceBid;
        copy.interfaceName = interfaceName;
        copy.taskId = currentTaskId;
        copy.host = host;
        copy.port = port;
        copy.multicastIp = multicastIp;
        copy.transferType = transferType;
        copy.transferProtocol = transferProtocol;
        copy.rpcEnabled = rpcEnabled;
        copy.devicePayloadFormat = devicePayloadFormat;
        copy.telemetryHeaderPosition = telemetryHeaderPosition;
        copy.protocolConfigId = protocolConfigId;
        copy.protocolConfigParams = protocolConfigParams;
        copy.receiveRateLimit = receiveRateLimit;
        copy.receiveRateLimitUnit = receiveRateLimitUnit;
        copy.parameterRangeCheckEnabled = parameterRangeCheckEnabled;
        copy.deviceSatelliteId = deviceSatelliteId;
        copy.deviceSatelliteName = deviceSatelliteName;
        copy.pdxpDecodePlan = pdxpDecodePlan;
        copy.pdxpDeviceRoutes = pdxpDeviceRoutes;
        copy.baselineSatellites = baselineSatellites;
        copy.calibrationConfigMap = calibrationConfigMap;
        // 第二步：首帧日志仍按接口启动周期去重，不随每帧复制而重新输出。
        copy.pdxpProcessingLogged = pdxpProcessingLogged;
        return copy;
    }

    /** 判断影响监听或处理分支的配置是否相同。 */
    public boolean hasSameRuntimeSettings(CollectInterfaceRuntimeConfig other) {
        // 逐项比较运行关键字段，任一变化都需要重启对应接口。
        return other != null
                && same(host, other.host)
                && same(port, other.port)
                && same(multicastIp, other.multicastIp)
                && same(transferType, other.transferType)
                && same(transferProtocol, other.transferProtocol)
                && same(rpcEnabled, other.rpcEnabled)
                && same(devicePayloadFormat, other.devicePayloadFormat)
                && same(telemetryHeaderPosition, other.telemetryHeaderPosition)
                && same(receiveRateLimit, other.receiveRateLimit)
                && same(receiveRateLimitUnit, other.receiveRateLimitUnit)
                && same(protocolConfigId, other.protocolConfigId)
                && same(protocolConfigParams, other.protocolConfigParams);
    }

    /** 对可空配置值执行一致性比较。 */
    private boolean same(Object first, Object second) {
        return first == null ? second == null : first.equals(second);
    }
}
