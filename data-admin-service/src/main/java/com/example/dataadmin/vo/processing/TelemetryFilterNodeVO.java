package com.example.dataadmin.vo.processing;

import com.example.dataadmin.enums.TelemetryFilterNodeType;
import com.example.dataadmin.enums.DeviceSatelliteType;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.ArrayList;
import java.util.List;

/** 遥测筛选树节点，搜索时附带匹配的子节点。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class TelemetryFilterNodeVO {
    /** 当前节点对应的设备、系统或参数主键。 */
    private Long id;
    /** 设备分组标识与参数解析配置一致。 */
    private String key;
    /** 实际设备的业务标识或卫星编码。 */
    private String code;
    /** 设备卫星类型。 */
    private String type;
    /** 节点显示名称。 */
    private String label;
    /** 节点类型编码。 */
    private String nodeType;
    /** 节点类型中文名称。 */
    private String nodeTypeName;
    /** 仅参数节点允许勾选。 */
    private boolean selectable;
    /** 参数的持久勾选状态。 */
    private boolean checked;
    /** 是否允许继续展开。 */
    private boolean hasChildren;
    /** 搜索结果所属设备卫星主键。 */
    private Long deviceSatelliteId;
    /** 搜索结果所属设备卫星名称。 */
    private String deviceSatelliteName;
    /** 搜索结果所属系统完整路径；未分类时为空。 */
    private String systemName;

    /** 设备分组成员或搜索结果的子节点。 */
    private List<TelemetryFilterNodeVO> children;

    /** 使用已有枚举设置节点类型和显示名称。 */
    public static TelemetryFilterNodeVO of(Long id, String label,
            TelemetryFilterNodeType type, boolean checked, boolean hasChildren) {
        TelemetryFilterNodeVO node = new TelemetryFilterNodeVO();
        node.id = id;
        node.label = label;
        node.nodeType = type.getCode();
        node.nodeTypeName = type.getLabel();
        node.selectable = type == TelemetryFilterNodeType.PARAMETER;
        node.checked = checked;
        node.hasChildren = hasChildren;
        return node;
    }

    /** 将参数解析配置中的设备或分组转换为筛选节点。 */
    public static TelemetryFilterNodeVO fromDeviceOption(DeviceSatelliteOptionVO option, boolean lazy) {
        boolean group = option.getChildren() != null;
        // 实际设备按页签规则显示名称和业务标识，缺少编码时显示名称。
        String label = option.getName();
        String code = option.getCode();
        if (!group && DeviceSatelliteType.DEVICE.getValue().equals(option.getType())
                && code != null && !code.trim().isEmpty()) {
            label = label + "_" + code;
        }
        TelemetryFilterNodeVO node = of(option.getId(), label,
                group ? TelemetryFilterNodeType.DEVICE_GROUP : TelemetryFilterNodeType.DEVICE, false, lazy);
        node.key = option.getKey();
        node.code = option.getCode();
        node.type = option.getType();
        return node;
    }

    /** 挂接已随响应返回的子节点。 */
    public void addChild(TelemetryFilterNodeVO child) {
        if (children == null) {
            children = new ArrayList<>();
        }
        children.add(child);
        hasChildren = true;
    }

    public List<TelemetryFilterNodeVO> getChildren() { return children; }
    public String getKey() { return key; }
    public String getCode() { return code; }
    public String getType() { return type; }
    public Long getId() { return id; }
    public String getLabel() { return label; }
    public String getNodeType() { return nodeType; }
    public String getNodeTypeName() { return nodeTypeName; }
    public boolean isSelectable() { return selectable; }
    public boolean isChecked() { return checked; }
    public boolean isHasChildren() { return hasChildren; }
    public Long getDeviceSatelliteId() { return deviceSatelliteId; }
    public void setDeviceSatelliteId(Long value) { this.deviceSatelliteId = value; }
    public String getDeviceSatelliteName() { return deviceSatelliteName; }
    public void setDeviceSatelliteName(String value) { this.deviceSatelliteName = value; }
    public String getSystemName() { return systemName; }
    public void setSystemName(String value) { this.systemName = value; }
}
