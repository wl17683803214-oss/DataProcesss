package com.example.common.greptime;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.sql.Timestamp;

/** 每日统计查询结果。 */
public class DailyTelemetryStatisticsRecord {
    public String taskId;
    public String satelliteCode;
    public String telemetryCode;
    public String telemetryName;
    public String telemetryStatus;
    public int stateIndex;
    public Double maxValue;
    public Double minValue;
    public Double avgValue;
    public Double variance;
    public String statDate;
    @JsonIgnore
    public Timestamp statTimestamp;
}
