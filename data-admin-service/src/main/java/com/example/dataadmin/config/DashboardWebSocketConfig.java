package com.example.dataadmin.config;

import com.example.dataadmin.service.DashboardService;
import com.example.dataadmin.service.DashboardWebSocketHandler;
import com.example.security.properties.AuthProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;

/** 总览的两个入口分别复用对应的页面查询。 */
@Configuration
@EnableWebSocket
@ConfigurationProperties(prefix = "dashboard.websocket")
public class DashboardWebSocketConfig {
    private long intervalMs = 1000;

    /** 校验推送间隔，防止无间隔查询。 */
    public void setIntervalMs(long intervalMs) {
        if (intervalMs <= 0) {
            throw new IllegalArgumentException("总览推送间隔必须大于零");
        }
        this.intervalMs = intervalMs;
    }

    @Bean(destroyMethod = "close")
    public DashboardWebSocketHandler collectionDashboardSocket(DashboardService service,
            ObjectMapper mapper, WebSocketTokenInterceptor auth) {
        // 采集总览继续按全局范围查询。
        return new DashboardWebSocketHandler(mapper, auth, intervalMs,
                range -> service.getCollectionDashboard(null, range));
    }

    @Bean(destroyMethod = "close")
    public DashboardWebSocketHandler processingDashboardSocket(DashboardService service,
            ObjectMapper mapper, WebSocketTokenInterceptor auth) {
        // 处理总览继续按全局范围查询。
        return new DashboardWebSocketHandler(mapper, auth, intervalMs,
                range -> service.getProcessingDashboard(null, range));
    }

    @Bean
    public WebSocketConfigurer dashboardRoutes(AuthProperties properties, DashboardService service,
            ObjectMapper mapper, WebSocketTokenInterceptor auth) {
        // 两个入口沿用已有的前端来源限制。
        String[] origins = properties.getAllowedOriginPatterns().toArray(new String[0]);
        DashboardWebSocketHandler collection = collectionDashboardSocket(service, mapper, auth);
        DashboardWebSocketHandler processing = processingDashboardSocket(service, mapper, auth);
        return registry -> {
            registry.addHandler(collection, "/ws/dashboard/collection").setAllowedOriginPatterns(origins);
            registry.addHandler(processing, "/ws/dashboard/processing").setAllowedOriginPatterns(origins);
        };
    }
}