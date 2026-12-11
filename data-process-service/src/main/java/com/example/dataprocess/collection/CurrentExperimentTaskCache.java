package com.example.dataprocess.collection;

import com.example.dataprocess.mapper.CurrentExperimentTaskMapper;
import com.example.dataprocess.mapper.CurrentExperimentTaskMapper.RunningTaskSatellite;
import com.example.common.enums.ExperimentTaskStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 所有采集接口共享的当前任务快照，仅在启动和任务事件通知时查库。 */
@Component
public class CurrentExperimentTaskCache {
    /** 缓存刷新日志。 */
    private static final Logger LOGGER = LoggerFactory.getLogger(CurrentExperimentTaskCache.class);
    /** 最新运行中任务查询组件。 */
    private final CurrentExperimentTaskMapper mapper;
    /** 单次发布全局任务与卫星任务映射，采集线程共享同一版本。 */
    private volatile Snapshot snapshot = new Snapshot(null, Collections.emptyMap());

    /** 注入已有业务库的数据访问组件。 */
    public CurrentExperimentTaskCache(CurrentExperimentTaskMapper mapper) {
        this.mapper = mapper;
    }

    /** 接收器创建之前初始化缓存，查库失败时阻止服务以未知归属开始采集。 */
    @PostConstruct
    public void initialize() {
        refresh();
    }

    /** 串行重查数据库最终状态，重复或乱序通知不会覆盖为旧任务。 */
    public synchronized String refresh() {
        // 第一步：查询已按开始时间和任务编号排序的运行中任务，失败时保留现有快照。
        List<RunningTaskSatellite> runningTasks =
                mapper.findRunningTaskSatellites(ExperimentTaskStatus.RUNNING.getCode());
        String latest = runningTasks.isEmpty() ? null : runningTasks.get(0).getTaskId();

        // 第二步：每个卫星只保留排序最靠前的任务，空代号不建立映射。
        Map<String, String> satelliteTasks = new HashMap<>();
        for (RunningTaskSatellite task : runningTasks) {
            if (task.getSatelliteCode() != null) {
                satelliteTasks.putIfAbsent(task.getSatelliteCode(), task.getTaskId());
            }
        }

        // 第三步：同时发布全局任务和不可修改的卫星映射。
        snapshot = new Snapshot(latest, Collections.unmodifiableMap(satelliteTasks));
        LOGGER.info("当前试验任务缓存已刷新，任务编号：{}，已匹配卫星数量：{}",
                latest == null ? "无运行中任务" : latest, satelliteTasks.size());
        return latest;
    }

    /** 单帧或单文件读取一次，后续异步处理不得再次改变其归属。 */
    public String currentTaskId() {
        return snapshot.getTaskId();
    }

    /** 收包时固定快照，后续解析出卫星代号后仍使用收到报文时的映射。 */
    public Snapshot currentSnapshot() {
        return snapshot;
    }

    /** 同一查询结果生成的全局任务与各卫星任务。 */
    public static final class Snapshot {
        private final String taskId;
        private final Map<String, String> satelliteTasks;

        private Snapshot(String taskId, Map<String, String> satelliteTasks) {
            this.taskId = taskId;
            this.satelliteTasks = satelliteTasks;
        }

        /** 获取最新的运行中任务，用于设备遥测和文件。 */
        public String getTaskId() {
            return taskId;
        }

        /** 使用原始字符串匹配卫星代号，查不到时返回空值。 */
        public String findSatelliteTaskId(String satelliteCode) {
            return satelliteCode == null ? null : satelliteTasks.get(satelliteCode.trim());
        }
    }
}
