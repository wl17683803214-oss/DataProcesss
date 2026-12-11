package com.example.dataprocess.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 当前运行中试验任务查询，查询语句统一维护在映射文件。 */
@Mapper
public interface CurrentExperimentTaskMapper {
    /** 按任务开始时间和任务编号排序，每行携带一个卫星代号。 */
    List<RunningTaskSatellite> findRunningTaskSatellites(@Param("status") Integer status);

    /** 运行中任务及其展开后的卫星代号，空代号表示任务未登记卫星。 */
    final class RunningTaskSatellite {
        private final String taskId;
        private final String satelliteCode;

        /** 接收映射查询返回的任务编号与卫星代号。 */
        public RunningTaskSatellite(String taskId, String satelliteCode) {
            this.taskId = taskId;
            this.satelliteCode = satelliteCode;
        }

        public String getTaskId() { return taskId; }
        public String getSatelliteCode() { return satelliteCode; }
    }
}
