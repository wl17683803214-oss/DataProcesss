package com.example.dataadmin.vo.processing;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.example.dataadmin.enums.DeviceSatelliteType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** DeviceSatelliteOptionVO对应的业务数据。 */
public class DeviceSatelliteOptionVO {
    /** 主键。 */
    private Long id;
    /** 设备卫星编码。 */
    private String code;
    /** 设备卫星名称。 */
    private String name;
    /** 类型：1卫星，2设备。 */
    private String type;

    /** 文件夹节点拥有独立标识和实际设备子节点。 */
    private String key;
    private List<DeviceSatelliteOptionVO> children;

    /** 按名称组织设备文件夹，并保留卫星节点和查询顺序。 */
    public static List<DeviceSatelliteOptionVO> groupDevices(List<DeviceSatelliteOptionVO> options) {
        Map<String, DeviceSatelliteOptionVO> folders = new LinkedHashMap<>();
        List<DeviceSatelliteOptionVO> result = new ArrayList<>();
        for (DeviceSatelliteOptionVO option : options) {
            if (!DeviceSatelliteType.DEVICE.getValue().equals(option.type)) {
                result.add(option);
                continue;
            }
            DeviceSatelliteOptionVO folder = folders.computeIfAbsent(option.name, name -> {
                DeviceSatelliteOptionVO node = new DeviceSatelliteOptionVO();
                node.name = name;
                node.type = option.type;
                node.key = "device-group:" + name;
                node.children = new ArrayList<>();
                result.add(node);
                return node;
            });
            folder.children.add(option);
        }
        return result;
    }

    /** 返回文件夹标识。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public String getKey() {
        return key;
    }

    /** 返回文件夹下的真实设备。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public List<DeviceSatelliteOptionVO> getChildren() {
        return children;
    }

    /** 获取实际设备或卫星主键，文件夹无主键。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public Long getId() {
        return id;
    }

    /** 设置主键。 */
    public void setId(Long id) {
        this.id = id;
    }

    /** 获取实际设备BID或卫星编码。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public String getCode() {
        return code;
    }

    /** 设置设备卫星编码。 */
    public void setCode(String code) {
        this.code = code;
    }

    /** 获取设备卫星名称。 */
    public String getName() {
        return name;
    }

    /** 设置设备卫星名称。 */
    public void setName(String name) {
        this.name = name;
    }

    /** 获取类型：1卫星，2设备。 */
    public String getType() {
        return type;
    }

    /** 设置类型：1卫星，2设备。 */
    public void setType(String type) {
        this.type = type;
    }
}
