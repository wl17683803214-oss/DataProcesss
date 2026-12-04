-- 保留卫星编码唯一索引，设备导入由事务锁保护。
BEGIN;
DROP INDEX IF EXISTS uk_device_satellite_task_type_code;
CREATE UNIQUE INDEX IF NOT EXISTS uk_device_satellite_active_satellite_code
    ON device_satellite (type, code) WHERE is_deleted = 0 AND type = '1';
-- 原地拆分能够识别的旧页签，保留主键以及参数和协议关联。
UPDATE device_satellite
SET name = btrim(split_part(name, '_', 1)),
    code = btrim(substr(code, strpos(code, '_') + 1)),
    update_time = current_timestamp
WHERE type = '2' AND is_deleted = 0 AND name = code
  AND strpos(code, '_') > 1
  AND btrim(split_part(code, '_', 1)) <> ''
  AND btrim(substr(code, strpos(code, '_') + 1)) <> '';
-- 为现有采集接口补充设备数据域格式，历史空值按原码处理。
ALTER TABLE collect_interface_config
    ADD COLUMN IF NOT EXISTS device_payload_format VARCHAR(8)
    CHECK (device_payload_format IN ('RAW', 'JSON'));
COMMENT ON COLUMN collect_interface_config.device_payload_format IS '设备PDXP数据域格式：RAW原码，JSON文本';
COMMENT ON COLUMN device_satellite.code IS '设备保存页签BID，卫星沿用原编码';
COMMENT ON COLUMN device_satellite.name IS '设备保存页签首个下划线前的名称，卫星沿用原名称';
COMMIT;

-- 输出未能拆分的旧记录及导入时需要人工核对的重复记录。
SELECT id, name, code
FROM device_satellite
WHERE type = '2' AND is_deleted = 0 AND name = code;

SELECT name, code, array_agg(id ORDER BY id) AS device_ids
FROM device_satellite
WHERE type = '2' AND is_deleted = 0
GROUP BY name, code
HAVING count(id) > 1;

