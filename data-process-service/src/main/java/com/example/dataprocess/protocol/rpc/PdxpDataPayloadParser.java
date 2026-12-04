package com.example.dataprocess.protocol.rpc;

import com.example.common.enums.TelemetryHeaderPosition;
import java.util.Arrays;

/** 按实际长度拆分PDXP数据域。 */
public final class PdxpDataPayloadParser {

    /** 自定义数据默认长度。 */
    public static final int CUSTOM_DATA_LENGTH = 5;
    /** 遥测帧头默认长度。 */
    public static final int TELEMETRY_HEADER_LENGTH = 4;

    /** 工具类不允许实例化。 */
    private PdxpDataPayloadParser() {
    }

    /** 保留默认五字节自定义数据和四字节遥测帧头的调用入口。 */
    public static PdxpDataPayload parse(byte[] payload) {
        return parse(payload, CUSTOM_DATA_LENGTH, TELEMETRY_HEADER_LENGTH);
    }

    /** 按配置长度拆分，长度为零的部分返回空数组。 */
    public static PdxpDataPayload parse(byte[] payload,
            int customDataLength, int telemetryHeaderLength) {
        // 原有调用继续采用帧头在后的布局。
        return parse(payload, customDataLength, telemetryHeaderLength, TelemetryHeaderPosition.REAR);
    }

    /** 根据接口选择的帧头位置拆分数据域。 */
    public static PdxpDataPayload parse(byte[] payload, int customDataLength,
            int telemetryHeaderLength, TelemetryHeaderPosition headerPosition) {
        // 第一步：拒绝负数配置，并按实际配置检查最小数据域长度。
        if (customDataLength < 0 || telemetryHeaderLength < 0) {
            throw new IllegalArgumentException("自定义数据和遥测帧头字节数不能为负数");
        }
        long minimumPayloadLength = (long) customDataLength + telemetryHeaderLength;
        if (payload == null || payload.length < minimumPayloadLength) {
            throw new IllegalArgumentException(
                    "PDXP数据域长度不能少于" + minimumPayloadLength
                            + "字节，实际长度："
                            + (payload == null ? 0 : payload.length));
        }

        // 第二步：按配置取得数据域开头的自定义数据，零长度不消耗任何字节。
        byte[] customData = Arrays.copyOfRange(
                payload, 0, customDataLength);
        // 第三步：帧头在前时紧跟自定义数据，在后时从数据域末尾截取。
        boolean headerInFront = headerPosition == TelemetryHeaderPosition.FRONT;
        int headerStart = headerInFront ? customDataLength : payload.length - telemetryHeaderLength;
        int headerEnd = headerStart + telemetryHeaderLength;
        byte[] telemetryHeader = Arrays.copyOfRange(payload, headerStart, headerEnd);

        // 第四步：取出自定义数据和帧头之外的连续遥测原码。
        int dataStart = headerInFront ? headerEnd : customDataLength;
        int dataEnd = headerInFront ? payload.length : headerStart;
        byte[] data = Arrays.copyOfRange(payload, dataStart, dataEnd);
        return new PdxpDataPayload(
                customData, data, telemetryHeader);
    }
}
