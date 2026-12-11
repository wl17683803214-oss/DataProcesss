package com.example.dataadmin.entity;

import com.example.common.enums.CollectionDataType;
import com.example.common.enums.DevicePayloadFormat;
import com.example.common.enums.TelemetryHeaderPosition;
import com.example.dataadmin.enums.BusinessEnums;
import com.example.dataadmin.enums.EnumData;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;

/**
 * 采集接口管理表实体。
 *
 * 对应数据库表 collect_interface_config，用于承载业务数据和MyBatis查询结果。
 */
public class CollectInterfaceConfig {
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
    /** 返回接收限速单位的前端显示标签。 */
    public String getReceiveRateLimitUnitName() {
        return receiveRateLimitUnit == null ? null
                : com.example.common.enums.CollectionRateUnit.require(receiveRateLimitUnit).getLabel();
    }

    /** 自增主键。 */
    private Long id;
    /** 接口名称。 */
    private String interfaceName;
    /** 接口类型：1外部接口 2内部接口。 */
    private Integer interfaceType;
    /** 发送方标识。 */
    private String sendFrom;
    /** 消息内容。 */
    private String messageContent;
    /** 传输方式：1UDP 2TCP 3HTTP。 */
    private Integer transferType;
    /** 传输协议：1 JSON，2 PDXP，3 FEP。 */
    private Integer transferProtocol;
    /** 协议配置ID。 */
    private Long protocolConfigId;

    /** 详情展示使用的协议配置名称，不参与新增和修改入库。 */
    private String protocolConfigName;

    /** UDP、TCP本机监听地址；HTTP对外接收IP或域名。 */
    private String host;
    /** UDP、TCP本机监听端口；HTTP对外接收端口。 */
    private Integer port;
    /** UDP组播地址，为空时按单播接收。 */
    private String multicastIp;
    /** HTTP采集接口接收路径，其他传输方式为空。 */
    private String receivePath;
    /** 根据系统访问协议、对外地址、端口和路径计算，不入库。 */
    private String receiveUrl;
    /** 启用状态：0禁用 1启用。 */
    private Integer enabled;
    /** 采集数据类型：0设备、1卫星、2指令响应。 */
    private Integer rpcEnabled;

    /** 分页查询读取的关联协议参数，仅供计算解扰状态。 */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String rpcConfigParams;

    public String getRpcConfigParams() {
        return rpcConfigParams;
    }

    public void setRpcConfigParams(String rpcConfigParams) {
        this.rpcConfigParams = rpcConfigParams;
    }

    /** 卫星接口使用关联协议的解扰状态。 */
    private Boolean descramble;

    public Boolean getDescramble() {
        return descramble;
    }

    public void setDescramble(Boolean descramble) {
        this.descramble = descramble;
    }

    /** 设备PDXP数据域格式，默认原码。 */
    private String devicePayloadFormat;

    /** 卫星遥测帧头位置编码，0在后，1在前。 */
    private Integer telemetryHeaderPosition;
    /** 长期累计采集量，PDXP按完整帧、FEP按完整文件计数。 */
    private Long dataPacketCount;
    /** 分页列表返回的最新采集速率，包含自动换算的单位，不参与配置入库。 */
    private String interfaceRateKbps;
    /** 接口备注。 */
    private String remark;
    /** 是否删除：0否 1是。 */
    private Integer isDeleted;
    /** 创建时间。 */
    private LocalDateTime createTime;
    /** 更新时间。 */
    private LocalDateTime updateTime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    /** 兼容既有内部调用，配置及全局记录不再具有任务归属。 */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public String getTaskId() { return null; }

    /** 兼容旧调用参数，不接收或保存任务绑定。 */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public void setTaskId(String ignored) { }

    public String getInterfaceName() {
        return interfaceName;
    }

    public void setInterfaceName(String interfaceName) {
        this.interfaceName = interfaceName;
    }

    public Integer getInterfaceType() {
        return interfaceType;
    }

    public void setInterfaceType(Integer interfaceType) {
        this.interfaceType = interfaceType;
    }

    /** 返回接口类型中文名称。 */
    public String getInterfaceTypeName() {
        return EnumData.labelOf(BusinessEnums.InterfaceType.values(), interfaceType);
    }

    public String getSendFrom() {
        return sendFrom;
    }

    public void setSendFrom(String sendFrom) {
        this.sendFrom = sendFrom;
    }

    public String getMessageContent() {
        return messageContent;
    }

    public void setMessageContent(String messageContent) {
        this.messageContent = messageContent;
    }

    public Integer getTransferType() {
        return transferType;
    }

    public void setTransferType(Integer transferType) {
        this.transferType = transferType;
    }

    /** 返回传输方式中文名称。 */
    public String getTransferTypeName() {
        return EnumData.labelOf(BusinessEnums.TransferType.values(), transferType);
    }

    public Integer getTransferProtocol() {
        return transferProtocol;
    }

    public void setTransferProtocol(Integer transferProtocol) {
        this.transferProtocol = transferProtocol;
    }

    /** 返回传输协议名称。 */
    public String getTransferProtocolName() {
        return EnumData.labelOf(
                BusinessEnums.TransferProtocol.values(), transferProtocol);
    }

    /** 获取详情关联的协议配置名称。 */
    public String getProtocolConfigName() {
        return protocolConfigName;
    }

    /** 接收详情查询返回的协议配置名称。 */
    public void setProtocolConfigName(String protocolConfigName) {
        this.protocolConfigName = protocolConfigName;
    }

    public Long getProtocolConfigId() {
        return protocolConfigId;
    }

    public void setProtocolConfigId(Long protocolConfigId) {
        this.protocolConfigId = protocolConfigId;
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

    /** 启用开关是在线状态的唯一依据，不读取历史状态列。 */
    public Integer getStatus() {
        return Integer.valueOf(1).equals(enabled) ? 1 : 0;
    }

    /** 返回由启用开关决定的在线状态中文名称。 */
    public String getStatusName() {
        return EnumData.labelOf(BusinessEnums.InterfaceStatus.values(), getStatus());
    }

    public Integer getEnabled() {
        return enabled;
    }

    /** 返回配置中保存的HTTP接收路径。 */
    public String getReceivePath() {
        return receivePath;
    }

    /** 接收保存或查询得到的HTTP接收路径。 */
    public void setReceivePath(String receivePath) {
        this.receivePath = receivePath;
    }

    /** 仅HTTP配置在地址完整时返回完整接收地址。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public String getReceiveUrl() {
        return receiveUrl;
    }

    /** 由业务层回填完整接收地址，不作为数据库字段。 */
    public void setReceiveUrl(String receiveUrl) {
        this.receiveUrl = receiveUrl;
    }

    public void setEnabled(Integer enabled) {
        this.enabled = enabled;
    }

    /** 返回启用状态中文名称。 */
    public String getEnabledName() {
        return EnumData.labelOf(BusinessEnums.Enabled.values(), enabled);
    }

    /** 读取卫星遥测帧头位置编码。 */
    public Integer getTelemetryHeaderPosition() {
        // 查询历史卫星接口时补齐默认值，供编辑表单回显。
        if (BusinessEnums.TransferProtocol.PDXP.getValue().equals(transferProtocol)
                && CollectionDataType.require(rpcEnabled) == CollectionDataType.SATELLITE) {
            return TelemetryHeaderPosition.require(telemetryHeaderPosition).getCode();
        }
        return null;
    }

    /** 设置卫星遥测帧头位置编码。 */
    public void setTelemetryHeaderPosition(Integer telemetryHeaderPosition) {
        this.telemetryHeaderPosition = telemetryHeaderPosition;
    }

    /** 返回卫星遥测帧头位置的中文标签。 */
    public String getTelemetryHeaderPositionName() {
        Integer position = getTelemetryHeaderPosition();
        return position == null ? null : TelemetryHeaderPosition.require(position).getLabel();
    }

    /** 获取设备数据域格式。 */
    public String getDevicePayloadFormat() {
        // 历史设备PDXP接口默认使用原码。
        if (BusinessEnums.TransferProtocol.PDXP.getValue().equals(transferProtocol)
                && CollectionDataType.require(rpcEnabled) == CollectionDataType.DEVICE) {
            return DevicePayloadFormat.require(devicePayloadFormat).getValue();
        }
        return null;
    }

    /** 设置设备数据域格式。 */
    public void setDevicePayloadFormat(String devicePayloadFormat) {
        this.devicePayloadFormat = devicePayloadFormat;
    }

    /** 返回数据域格式的中文标签。 */
    public String getDevicePayloadFormatName() {
        String format = getDevicePayloadFormat();
        return format == null ? null : DevicePayloadFormat.require(format).getLabel();
    }

    public Integer getRpcEnabled() {
        return rpcEnabled;
    }

    public void setRpcEnabled(Integer rpcEnabled) {
        this.rpcEnabled = rpcEnabled;
    }

    /** 返回采集数据类型的中文名称。 */
    public String getRpcEnabledName() {
        return CollectionDataType.require(rpcEnabled).getLabel();
    }

    public Long getDataPacketCount() {
        return dataPacketCount;
    }

    public void setDataPacketCount(Long dataPacketCount) {
        this.dataPacketCount = dataPacketCount;
    }

    /** 仅在分页列表加载实时指标后返回采集速率。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public String getInterfaceRateKbps() {
        return interfaceRateKbps;
    }

    /** 回填分页列表的实时采集速率及单位。 */
    public void setInterfaceRateKbps(String interfaceRateKbps) {
        this.interfaceRateKbps = interfaceRateKbps;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public Integer getIsDeleted() {
        return isDeleted;
    }

    public void setIsDeleted(Integer isDeleted) {
        this.isDeleted = isDeleted;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }

    public LocalDateTime getUpdateTime() {
        return updateTime;
    }

    public void setUpdateTime(LocalDateTime updateTime) {
        this.updateTime = updateTime;
    }

}
