package com.example.common.enums;

/** 设备PDXP数据域的内容格式。 */
public enum DevicePayloadFormat {
    RAW("RAW", "原码"),
    JSON("JSON", "JSON");

    private final String value;
    private final String label;

    /** 绑定存储值和显示标签。 */
    DevicePayloadFormat(String value, String label) {
        this.value = value;
        this.label = label;
    }

    /** 返回存储值。 */
    public String getValue() {
        return value;
    }

    /** 返回显示标签。 */
    public String getLabel() {
        return label;
    }

    /** 历史空值沿用原码，显式提交的值必须有效。 */
    public static DevicePayloadFormat require(String value) {
        if (value == null) {
            return RAW;
        }
        for (DevicePayloadFormat format : values()) {
            if (format.value.equals(value)) {
                return format;
            }
        }
        throw new IllegalArgumentException("设备数据域格式只能是RAW或JSON");
    }
}
