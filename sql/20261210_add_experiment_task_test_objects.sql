-- 补充试验任务的卫星代号列表，历史任务缺省为空数组。
BEGIN;

ALTER TABLE experiment_task
    ADD COLUMN IF NOT EXISTS test_objects TEXT[] NOT NULL DEFAULT ARRAY[]::TEXT[];

COMMENT ON COLUMN experiment_task.test_objects IS '本轮试验的卫星代号列表，保留前导零';

COMMIT;
