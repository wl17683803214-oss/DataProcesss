package com.example.dataadmin.enums;

import com.example.common.enums.CollectionDataType;
import com.example.common.enums.DevicePayloadFormat;
import com.example.common.enums.TelemetryHeaderPosition;
import com.example.common.enums.ExperimentTaskStatus;
import com.example.dataadmin.vo.EnumOptionVO;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 按控制器整理其页面涉及的全部固定枚举。 */
public final class ControllerEnumData {

    /** 工具类不允许实例化。 */
    private ControllerEnumData() {
    }

    /** 返回不包含固定枚举的空数据。 */
    public static Map<String, List<EnumOptionVO>> empty() {
        return EnumData.create();
    }

    /** 返回试验任务模块枚举。 */
    public static Map<String, List<EnumOptionVO>> experimentTask() {
        Map<String, List<EnumOptionVO>> data = EnumData.create();
        // 管理端展示和处理端缓存共用同一状态枚举，避免跨服务重复维护编码。
        List<EnumOptionVO> taskStatuses = new ArrayList<>();
        for (ExperimentTaskStatus status : ExperimentTaskStatus.values()) {
            taskStatuses.add(new EnumOptionVO(status.getValue(), status.getLabel()));
        }
        data.put("taskStatus", taskStatuses);
        EnumData.add(data, "endReason", TaskEndReason.values());
        return data;
    }

    /** 返回首页总览模块枚举。 */
    public static Map<String, List<EnumOptionVO>> dashboard() {
        Map<String, List<EnumOptionVO>> data = EnumData.create();
        EnumData.add(data, "range", DashboardRange.values());
        EnumData.add(data, "dataType", BusinessEnums.ProcessingDataType.values());
        EnumData.add(data, "status", BusinessEnums.InterfaceStatus.values());
        return data;
    }

    /** 返回采集管理模块枚举。 */
    public static Map<String, List<EnumOptionVO>> collection() {
        Map<String, List<EnumOptionVO>> data = EnumData.create();
        // 复用公共采集速率单位，保存英文值并向前端提供单位标签。
        List<EnumOptionVO> rateUnits = new ArrayList<>();
        for (com.example.common.enums.CollectionRateUnit unit
                : com.example.common.enums.CollectionRateUnit.values()) {
            rateUnits.add(new EnumOptionVO(unit.getValue(), unit.getLabel()));
        }
        data.put("receiveRateLimitUnit", rateUnits);
        EnumData.add(data, "interfaceType", BusinessEnums.InterfaceType.values());
        EnumData.add(data, "transferType", BusinessEnums.TransferType.values());
        EnumData.add(data, "transferProtocol", BusinessEnums.TransferProtocol.values());
        // 采集数据类型由两个服务共用编码，向页面提供三个中文选项。
        List<EnumOptionVO> dataTypes = new ArrayList<>();
        for (CollectionDataType type
                : CollectionDataType.values()) {
            dataTypes.add(new EnumOptionVO(type.getCode(), type.getLabel()));
        }
        data.put("rpcEnabled", dataTypes);
        // 从公共枚举读取设备数据域格式选项。
        List<EnumOptionVO> payloadFormats = new ArrayList<>();
        for (DevicePayloadFormat format : DevicePayloadFormat.values()) {
            payloadFormats.add(new EnumOptionVO(format.getValue(), format.getLabel()));
        }
        data.put("devicePayloadFormat", payloadFormats);
        // 帧头位置选项与保存编码共用同一个枚举。
        List<EnumOptionVO> headerPositions = new ArrayList<>();
        for (TelemetryHeaderPosition position : TelemetryHeaderPosition.values()) {
            headerPositions.add(new EnumOptionVO(position.getCode(), position.getLabel()));
        }
        data.put("telemetryHeaderPosition", headerPositions);
        EnumData.add(data, "protocolType", BusinessEnums.ProtocolType.values());
        EnumData.add(data, "status", BusinessEnums.InterfaceStatus.values());
        EnumData.add(data, "enabled", BusinessEnums.Enabled.values());
        return data;
    }

    /** 返回处理管理模块枚举。 */
    public static Map<String, List<EnumOptionVO>> processing() {
        Map<String, List<EnumOptionVO>> data = EnumData.create();
        // 遥测类型直接复用协议定义，提供英文值和中文选项。
        data.put("telemetryType", TelemetryTypeOptions.options());
        EnumData.add(data, "taskStatus", BusinessEnums.ProcessTaskStatus.values());
        EnumData.add(data, "ruleEnabled", BusinessEnums.Enabled.values());
        EnumData.add(data, "storeFlag", BusinessEnums.YesNo.values());
        EnumData.add(data, "alarmFlag", BusinessEnums.YesNo.values());
        EnumData.add(data, "deviceSatelliteType", DeviceSatelliteType.values());
        EnumData.add(data, "selectionType", BusinessEnums.SelectionType.values());
        return data;
    }

    /** 返回卫星目录管理模块枚举。 */
    public static Map<String, List<EnumOptionVO>> satelliteManagement() {
        Map<String, List<EnumOptionVO>> data = EnumData.create();
        // 复用通用启用枚举，仅为本模块提供英文值，其他模块保持原有数字值。
        List<EnumOptionVO> options = new ArrayList<>();
        for (BusinessEnums.Enabled status : BusinessEnums.Enabled.values()) {
            options.add(new EnumOptionVO(status.getStorageValue(), status.getLabel()));
        }
        data.put("enable", options);
        return data;
    }

    /** 返回校准管理模块枚举。 */
    public static Map<String, List<EnumOptionVO>> calibration() {
        Map<String, List<EnumOptionVO>> data = EnumData.create();
        EnumData.add(data, "detectMethod", BusinessEnums.DetectMethod.values());
        EnumData.add(data, "dynamicUpdate", BusinessEnums.YesNo.values());
        EnumData.add(data, "autoClean", BusinessEnums.YesNo.values());
        EnumData.add(data, "enabled", BusinessEnums.Enabled.values());
        EnumData.add(data, "isOutlier", BusinessEnums.YesNo.values());
        return data;
    }

    /** 返回告警管理模块枚举。 */
    public static Map<String, List<EnumOptionVO>> alarm() {
        Map<String, List<EnumOptionVO>> data = EnumData.create();
        // 来源和事件类型来自公共枚举，管理服务和处理服务保持一致。
        List<EnumOptionVO> sources = new ArrayList<EnumOptionVO>();
        for (com.example.common.enums.DataAlarmSource source : com.example.common.enums.DataAlarmSource.values()) {
            sources.add(new EnumOptionVO(source.getValue(), source.getLabel()));
        }
        data.put("dataAlarmSource", sources);
        List<EnumOptionVO> types = new java.util.ArrayList<EnumOptionVO>();
        for (com.example.common.enums.DataAlarmType type : com.example.common.enums.DataAlarmType.values()) {
            types.add(new EnumOptionVO(type.name(), type.getLabel()));
        }
        data.put("dataAlarmEventType", types);
        EnumData.add(data, "dataAlarmLevel", BusinessEnums.DataAlarmLevel.values());
        EnumData.add(data, "dataAlarmStatus", BusinessEnums.DataAlarmStatus.values());
        EnumData.add(data, "systemAlarmLevel", BusinessEnums.SystemAlarmLevel.values());
        EnumData.add(data, "systemAlarmStatus", BusinessEnums.SystemAlarmStatus.values());
        // 系统告警类型与监测指标复用同一编码定义，不重复创建类型枚举。
        EnumData.add(data, "systemAlarmType", SystemMonitorMetric.values());
        EnumData.add(data, "serviceStatus", SystemMonitorServiceStatus.values());
        EnumData.add(data, "metricCode", SystemMonitorMetric.values());
        EnumData.add(data, "heartbeatStatus", SystemHeartbeatStatus.values());
        EnumData.add(data, "changeType", SystemHealthAlarmChangeType.values());
        return data;
    }

    /** 返回可视化模块枚举。 */
    public static Map<String, List<EnumOptionVO>> visualization() {
        Map<String, List<EnumOptionVO>> data = EnumData.create();
        EnumData.add(data, "widgetType", BusinessEnums.WidgetType.values());
        EnumData.add(data, "enabled", BusinessEnums.Visible.values());
        EnumData.add(data, "isSelected", BusinessEnums.Selected.values());
        EnumData.add(data, "selectionType", BusinessEnums.SelectionType.values());
        return data;
    }

    /** 返回用户模块枚举。 */
    public static Map<String, List<EnumOptionVO>> user() {
        Map<String, List<EnumOptionVO>> data = EnumData.create();
        EnumData.add(data, "status", BusinessEnums.Enabled.values());
        return data;
    }

    /** 返回角色与菜单模块枚举。 */
    public static Map<String, List<EnumOptionVO>> role() {
        Map<String, List<EnumOptionVO>> data = EnumData.create();
        EnumData.add(data, "status", BusinessEnums.Enabled.values());
        return data;
    }

    /** 返回系统日志模块枚举。 */
    public static Map<String, List<EnumOptionVO>> systemLog() {
        Map<String, List<EnumOptionVO>> data = EnumData.create();
        EnumData.add(data, "logLevel", SystemLogLevel.values());
        // 人工操作和枚举选项引用同一个来源枚举，数据库编码与展示名称分开维护。
        EnumData.add(data, "logSource", SystemLogSource.values());
        return data;
    }
}
