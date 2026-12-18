package com.example.dataadmin.service.monitor.support;

import com.example.dataadmin.config.SystemMonitorProperties;
import java.io.BufferedReader;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 系统告警和处理页面共用的资源采集组件。 */
@Component
public class SystemResourceMetrics {

    private final SystemMonitorProperties properties;
    private long previousTotal;
    private long previousIdle;
    private boolean hasBaseline;
    private volatile Double cpuUsage;

    public SystemResourceMetrics(SystemMonitorProperties properties) {
        this.properties = properties;
    }

    /** 返回最近一次整机采样，尚无有效读数时返回空值。 */
    public Double readCpuUsage() {
        return cpuUsage;
    }

    /** 定时采集整机累计计数，两个业务入口共用采样结果。 */
    @Scheduled(fixedDelay = 1000)
    public void sampleCpuUsage() {
        try (BufferedReader reader = Files.newBufferedReader(Paths.get(properties.getHostCpuStatPath()))) {
            // 读取所有核心汇总，访客时间已计入用户时间，无需重复相加。
            String line = reader.readLine();
            String[] fields = line == null ? new String[0] : line.trim().split("\\s+");
            if (fields.length < 9 || !"cpu".equals(fields[0])) {
                throw new IOException("整机CPU统计格式无效");
            }
            long total = 0;
            for (int index = 1; index <= 8; index++) {
                total += Long.parseLong(fields[index]);
            }
            // 按两次计数的差值计算非空闲百分比。
            long idle = Long.parseLong(fields[4]);
            long elapsed = total - previousTotal;
            long idleElapsed = idle - previousIdle;
            cpuUsage = hasBaseline && elapsed > 0 && idleElapsed >= 0 && idleElapsed <= elapsed
                    ? Math.round((elapsed - idleElapsed) * 10000D / elapsed) / 100D : null;
            previousTotal = total;
            previousIdle = idle;
            hasBaseline = true;
        } catch (IOException | IllegalArgumentException exception) {
            // 采样失败后重新建立基线，缺失期间跳过CPU告警判定。
            hasBaseline = false;
            cpuUsage = null;
        }
    }

    /** 读取机器已使用物理内存占总物理内存的百分比。 */
    public double readMemoryUsage() {
        // 第一步：检查当前运行环境是否支持物理内存采集。
        java.lang.management.OperatingSystemMXBean operatingSystem =
                ManagementFactory.getOperatingSystemMXBean();
        if (!(operatingSystem instanceof com.sun.management.OperatingSystemMXBean)) {
            return 0D;
        }
        // 第二步：按总物理内存和空闲物理内存计算使用百分比。
        com.sun.management.OperatingSystemMXBean bean =
                (com.sun.management.OperatingSystemMXBean) operatingSystem;
        long total = bean.getTotalPhysicalMemorySize();
        return total <= 0L ? 0D : Math.round(
                (total - bean.getFreePhysicalMemorySize()) * 100D / total * 100D) / 100D;
    }
}
