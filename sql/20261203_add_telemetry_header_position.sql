-- 保存卫星PDXP接口的遥测帧头位置，历史空值由服务按帧头在后读取。
ALTER TABLE collect_interface_config
    ADD COLUMN IF NOT EXISTS telemetry_header_position INTEGER
    CHECK (telemetry_header_position IN (0, 1));

COMMENT ON COLUMN collect_interface_config.telemetry_header_position
    IS '卫星PDXP遥测帧头位置：0帧头在后，1帧头在前，历史空值按0读取';
