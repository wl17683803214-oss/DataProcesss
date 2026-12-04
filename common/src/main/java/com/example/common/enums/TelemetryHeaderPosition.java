package com.example.common.enums;

/** 卫星PDXP数据域中遥测帧头的位置。 */
public enum TelemetryHeaderPosition {
    REAR(0, "帧头在后"),
    FRONT(1, "帧头在前");

    private final int code;
    private final String label;

    /** 绑定持久化编码和查询标签。 */
    TelemetryHeaderPosition(int code, String label) {
        this.code = code;
        this.label = label;
    }

    public int getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    /** 兼容未配置帧头位置的历史接口，并校验显式指定的编码。 */
    public static TelemetryHeaderPosition require(Integer code) {
        if (code == null) {
            return REAR;
        }
        for (TelemetryHeaderPosition position : values()) {
            if (position.code == code) {
                return position;
            }
        }
        throw new IllegalArgumentException("遥测帧头位置只能为0（帧头在后）或1（帧头在前）");
    }
}
