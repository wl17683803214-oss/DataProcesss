package com.example.dataprocess.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.spi.FilterReply;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GreptimeTimingLogFilterTest {
    @Test
    void onlySuppressesZeroCopyInfoWhenTimingLogDisabled() {
        TimingLogProperties properties = new TimingLogProperties();
        GreptimeTimingLogFilter filter = new GreptimeTimingLogFilter(properties);
        LoggerContext context = new LoggerContext();
        try {
            Logger sdk = context.getLogger("io.greptime.BulkWriteService");
            String message = "Enabling zero-copy write mode for improved performance";
            assertEquals(FilterReply.NEUTRAL, filter.decide(null, sdk, Level.INFO, message, null, null));
            properties.setEnabled(false);
            assertEquals(FilterReply.DENY, filter.decide(null, sdk, Level.INFO, message, null, null));
            assertEquals(FilterReply.NEUTRAL, filter.decide(null, sdk, Level.WARN, message, null, null));
            assertEquals(FilterReply.NEUTRAL, filter.decide(null, sdk, Level.ERROR, message, null, null));
            assertEquals(FilterReply.NEUTRAL, filter.decide(null, sdk, Level.INFO, "Other SDK message", null, null));
            properties.setEnabled(true);
            assertEquals(FilterReply.NEUTRAL, filter.decide(null, sdk, Level.INFO, message, null, null));
        } finally {
            context.stop();
        }
    }
}
