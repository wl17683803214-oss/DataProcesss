package com.example.dataadmin.service;

import com.example.common.greptime.DailyTelemetryStatisticsRecord;
import com.example.common.greptime.GreptimeStore;
import com.example.common.response.PageResult;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** 查询已生成的每日遥测统计结果。 */
@Service
public class DailyTelemetryStatisticsQueryService {
    private final GreptimeStore store;
    private final ZoneId zone;

    public DailyTelemetryStatisticsQueryService(GreptimeStore store,
            @Value("${telemetry.daily-statistics.zone:Asia/Shanghai}") String zone) {
        this.store = store;
        this.zone = ZoneId.of(zone);
    }

    /** 手动补算指定自然日，未指定时统计昨日。 */
    public synchronized Map<String, Object> calculate(LocalDate date) {
        LocalDate today = LocalDate.now(zone);
        LocalDate statDate = date == null ? today.minusDays(1) : date;
        if (statDate.isAfter(today)) {
            throw new IllegalArgumentException("统计日期不能晚于今天");
        }
        Timestamp start = Timestamp.from(statDate.atStartOfDay(zone).toInstant());
        Timestamp end = Timestamp.from(statDate.plusDays(1).atStartOfDay(zone).toInstant());
        int count = store.calculateDailyStatistics(start, end);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("statDate", statDate.toString());
        result.put("count", count);
        return result;
    }

    public PageResult<DailyTelemetryStatisticsRecord> page(String taskId, String telemetryCode,
            String status, LocalDate startTime, LocalDate endTime, int pageNum, int pageSize) {
        if (startTime != null && endTime != null && startTime.isAfter(endTime)) {
            throw new IllegalArgumentException("开始日期不能晚于结束日期");
        }
        if (pageNum < 1 || pageSize < 1) {
            throw new IllegalArgumentException("pagenum和pagesize必须大于0");
        }
        Map<String, Object> query = new HashMap<>();
        query.put("taskId", taskId);
        query.put("telemetryCode", telemetryCode);
        query.put("status", status);
        if (startTime != null) {
            query.put("startTime", Timestamp.from(startTime.atStartOfDay(zone).toInstant()));
        }
        if (endTime != null) {
            query.put("endTime", Timestamp.from(endTime.plusDays(1).atStartOfDay(zone).toInstant()));
        }
        query.put("pageSize", pageSize);
        long offset = (pageNum - 1L) * pageSize;
        query.put("offset", offset);
        long total = store.countDailyStatistics(query);
        List<DailyTelemetryStatisticsRecord> records = offset >= total
                ? Collections.emptyList() : store.pageDailyStatistics(query);
        for (DailyTelemetryStatisticsRecord record : records) {
            record.statDate = record.statTimestamp.toInstant().atZone(zone).toLocalDate().toString();
        }
        return new PageResult<>(pageNum, pageSize, total, records);
    }
}
