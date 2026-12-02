package com.example.dataprocess.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;
import org.slf4j.LoggerFactory;
import org.slf4j.Marker;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;

/** 仅将 GreptimeDB SDK 零拷贝写入提示纳入统一耗时日志开关。 */
@Component
public class GreptimeTimingLogFilter extends TurboFilter {
    private static final String SDK_LOGGER = "io.greptime.BulkWriteService";
    private static final String ZERO_COPY_MESSAGE = "Enabling zero-copy write mode for improved performance";
    private final TimingLogProperties timingLog;
    private LoggerContext loggerContext;

    public GreptimeTimingLogFilter(TimingLogProperties timingLog) {
        this.timingLog = timingLog;
    }

    @PostConstruct
    public void register() {
        if (LoggerFactory.getILoggerFactory() instanceof LoggerContext) {
            loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();
            setContext(loggerContext);
            start();
            loggerContext.addTurboFilter(this);
        }
    }

    @PreDestroy
    public void unregister() {
        if (loggerContext != null) {
            loggerContext.getTurboFilterList().remove(this);
            stop();
        }
    }

    @Override
    public FilterReply decide(Marker marker, Logger logger, Level level, String format,
            Object[] params, Throwable throwable) {
        if (!timingLog.isEnabled() && Level.INFO.equals(level) && logger != null
                && SDK_LOGGER.equals(logger.getName()) && ZERO_COPY_MESSAGE.equals(format)) {
            return FilterReply.DENY;
        }
        return FilterReply.NEUTRAL;
    }
}
