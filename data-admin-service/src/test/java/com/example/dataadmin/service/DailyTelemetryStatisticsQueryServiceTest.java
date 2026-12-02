package com.example.dataadmin.service;

import com.example.common.greptime.DailyTelemetryStatisticsRecord;
import com.example.common.greptime.GreptimeStore;
import com.example.common.response.PageResult;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.Instant;
import java.util.Collections;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DailyTelemetryStatisticsQueryServiceTest {
    @Test
    void triggersCalculationForRequestedDate() {
        GreptimeStore store = mock(GreptimeStore.class);
        Timestamp start = Timestamp.from(Instant.parse("2026-01-01T16:00:00Z"));
        Timestamp end = Timestamp.from(Instant.parse("2026-01-02T16:00:00Z"));
        when(store.calculateDailyStatistics(start, end)).thenReturn(12);
        DailyTelemetryStatisticsQueryService service = new DailyTelemetryStatisticsQueryService(store, "Asia/Shanghai");
        java.util.Map<String, Object> result = service.calculate(LocalDate.of(2026, 1, 2));
        assertEquals("2026-01-02", result.get("statDate"));
        assertEquals(12, result.get("count"));
        verify(store).calculateDailyStatistics(start, end);
        assertThrows(IllegalArgumentException.class, () -> service.calculate(LocalDate.of(9999, 1, 1)));
    }

    @Test
    void queriesDateAndStatusWithDatabasePagination() {
        GreptimeStore store = mock(GreptimeStore.class);
        when(store.countDailyStatistics(anyMap())).thenReturn(21L);
        DailyTelemetryStatisticsRecord record = new DailyTelemetryStatisticsRecord();
        record.statTimestamp = Timestamp.from(Instant.parse("2026-11-28T16:00:00Z"));
        when(store.pageDailyStatistics(anyMap())).thenReturn(Collections.singletonList(record));
        DailyTelemetryStatisticsQueryService service = new DailyTelemetryStatisticsQueryService(store, "Asia/Shanghai");
        PageResult<DailyTelemetryStatisticsRecord> result = service.page("T1", "TM001", "A",
                LocalDate.of(2026, 11, 28), LocalDate.of(2026, 11, 29), 2, 10);
        assertEquals(Long.valueOf(21), result.getTotal());
        assertEquals("2026-11-29", result.getRecords().get(0).statDate);
        verify(store).pageDailyStatistics(argThat(query -> "T1".equals(query.get("taskId"))
                && "TM001".equals(query.get("telemetryCode")) && "A".equals(query.get("status"))
                && Long.valueOf(10).equals(query.get("offset"))
                && Timestamp.from(Instant.parse("2026-11-27T16:00:00Z")).equals(query.get("startTime"))
                && Timestamp.from(Instant.parse("2026-11-29T16:00:00Z")).equals(query.get("endTime"))));
    }

    @Test
    void queriesAllDatesAndFiltersWhenOmitted() {
        GreptimeStore store = mock(GreptimeStore.class);
        DailyTelemetryStatisticsRecord record = new DailyTelemetryStatisticsRecord();
        record.statTimestamp = Timestamp.from(Instant.parse("2026-11-28T16:00:00Z"));
        when(store.countDailyStatistics(anyMap())).thenReturn(1L);
        when(store.pageDailyStatistics(anyMap())).thenReturn(Collections.singletonList(record));
        DailyTelemetryStatisticsQueryService service = new DailyTelemetryStatisticsQueryService(store, "Asia/Shanghai");
        assertEquals("2026-11-29", service.page(null, null, null, null, null, 1, 10).getRecords().get(0).statDate);
        verify(store).pageDailyStatistics(argThat(query -> query.get("taskId") == null
                && query.get("telemetryCode") == null && query.get("status") == null
                && query.get("startTime") == null && query.get("endTime") == null));
    }

    @Test
    void skipsPageQueryWhenNoResultsAndRejectsInvalidPage() {
        GreptimeStore store = mock(GreptimeStore.class);
        DailyTelemetryStatisticsQueryService service = new DailyTelemetryStatisticsQueryService(store, "Asia/Shanghai");
        assertTrue(service.page("T1", "TM001", null, LocalDate.of(2026, 11, 29), null, 1, 10).getRecords().isEmpty());
        verify(store, never()).pageDailyStatistics(anyMap());
        assertThrows(IllegalArgumentException.class, () -> service.page("T1", "TM001", null,
                LocalDate.of(2026, 11, 29), null, 0, 10));
        assertThrows(IllegalArgumentException.class, () -> service.page(null, null, null,
                LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 29), 1, 10));
    }
}
