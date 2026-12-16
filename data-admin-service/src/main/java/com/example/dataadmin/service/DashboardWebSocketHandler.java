package com.example.dataadmin.service;

import com.example.common.response.ApiResponse;
import com.example.dataadmin.config.WebSocketTokenInterceptor;
import com.example.dataadmin.enums.DashboardRange;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

/** 同一页面按时间范围共享全量查询，每条连接独立发送。 */
public class DashboardWebSocketHandler extends TextWebSocketHandler implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(DashboardWebSocketHandler.class);
    private final ObjectMapper mapper;
    private final WebSocketTokenInterceptor auth;
    private final long intervalMs;
    private final Function<DashboardRange, Object> query;
    private final Map<DashboardRange, Group> groups = new EnumMap<>(DashboardRange.class);
    private final ScheduledThreadPoolExecutor scheduler =
            new ScheduledThreadPoolExecutor(DashboardRange.values().length + 1);
    private final ThreadPoolExecutor senders = new ThreadPoolExecutor(
            4, 4, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(512));

    public DashboardWebSocketHandler(ObjectMapper mapper, WebSocketTokenInterceptor auth,
            long intervalMs, Function<DashboardRange, Object> query) {
        // 每个范围只有一条查询任务链，首次订阅时启动。
        this.mapper = mapper;
        this.auth = auth;
        this.intervalMs = intervalMs;
        this.query = query;
        for (DashboardRange range : DashboardRange.values()) {
            groups.put(range, new Group(range));
        }
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        // 未在十秒内提交令牌的连接不参与推送。
        scheduler.schedule(() -> {
            if (!session.getAttributes().containsKey("dashboardRange")) {
                disconnect(session, CloseStatus.POLICY_VIOLATION);
            }
        }, 10, TimeUnit.SECONDS);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        // 首条消息只接收登录令牌，范围由连接地址确定。
        if (session.getAttributes().containsKey("dashboardRange")) {
            return;
        }
        try {
            String token = mapper.readTree(message.getPayload()).path("accessToken").asText();
            auth.authenticate(token);
            // 复用总览范围枚举，未指定时默认近三小时。
            String value = UriComponentsBuilder.fromUri(session.getUri()).build(true)
                    .getQueryParams().getFirst("range");
            DashboardRange range = value == null || value.isEmpty()
                    ? DashboardRange.THREE_HOURS : DashboardRange.fromValue(value);
            session.getAttributes().put("dashboardRange", range);
            groups.get(range).subscribe(new Client(session, token));
        } catch (IOException | SecurityException | IllegalArgumentException ex) {
            // 不回显令牌和内部异常。
            disconnect(session, CloseStatus.POLICY_VIOLATION);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        // 断开后及时释放订阅。
        remove(session);
    }

    private void remove(WebSocketSession session) {
        // 未认证连接没有对应的订阅组。
        Object range = session.getAttributes().get("dashboardRange");
        if (range != null) {
            groups.get(range).unsubscribe(session.getId());
        }
    }

    private void disconnect(WebSocketSession session, CloseStatus status) {
        // 即使底层关闭失败也先停止推送。
        remove(session);
        try {
            session.close(status);
        } catch (IOException ex) {
            LOG.debug("总览连接关闭失败", ex);
        }
    }

    private final class Group implements Runnable {
        private final DashboardRange range;
        private final Map<String, Client> clients = new ConcurrentHashMap<>();
        private boolean running;
        private String latest;

        Group(DashboardRange range) {
            this.range = range;
        }

        synchronized void subscribe(Client client) {
            // 已有订阅时立即复用当前快照，查询中的首批连接一起接收结果。
            if (!client.session.isOpen()) {
                return;
            }
            clients.put(client.session.getId(), client);
            if (!running) {
                running = true;
                scheduler.execute(this);
            } else if (latest != null) {
                client.send(latest);
            }
        }

        synchronized void unsubscribe(String id) {
            // 最后一条连接离开后清除快照。
            clients.remove(id);
            if (clients.isEmpty()) {
                latest = null;
            }
        }

        @Override
        public void run() {
            // 无人订阅时结束任务链，不访问数据库。
            synchronized (this) {
                if (clients.isEmpty()) {
                    running = false;
                    return;
                }
            }
            long start = System.nanoTime();
            try {
                // 每轮只查询及序列化一次，沿用原接口响应结构。
                String payload = mapper.writeValueAsString(ApiResponse.success(query.apply(range)));
                synchronized (this) {
                    if (!clients.isEmpty()) {
                        latest = payload;
                        clients.values().forEach(client -> client.send(payload));
                    }
                }
            } catch (Exception ex) {
                LOG.warn("总览查询失败，将在下一轮重试，范围为{}", range.getLabel(), ex);
            } finally {
                // 按开始时间计算下一轮，慢查询跳过错过的周期。
                long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                if (!scheduler.isShutdown()) {
                    scheduler.schedule(this, intervalMs - elapsed % intervalMs, TimeUnit.MILLISECONDS);
                }
            }
        }
    }

    private final class Client {
        private final WebSocketSession session;
        private final String token;
        private final AtomicBoolean sending = new AtomicBoolean();
        private long nextCheck = System.nanoTime() + TimeUnit.MINUTES.toNanos(1);

        Client(WebSocketSession session, String token) {
            this.session = session;
            this.token = token;
        }

        void send(String payload) {
            // 慢连接跳过繁忙期间的快照，避免积压或并发写入。
            if (!sending.compareAndSet(false, true)) {
                return;
            }
            try {
                senders.execute(() -> deliver(payload));
            } catch (java.util.concurrent.RejectedExecutionException ex) {
                // 队列已满时等待下轮全量刷新。
                sending.set(false);
            }
        }

        void deliver(String payload) {
            try {
                // 与遥测连接一致，每分钟复核一次登录状态。
                if (System.nanoTime() >= nextCheck) {
                    auth.authenticate(token);
                    nextCheck = System.nanoTime() + TimeUnit.MINUTES.toNanos(1);
                }
                // 每次均发送独立完整的文本消息。
                session.sendMessage(new TextMessage(payload));
            } catch (SecurityException ex) {
                disconnect(session, CloseStatus.POLICY_VIOLATION);
            } catch (IOException | RuntimeException ex) {
                disconnect(session, CloseStatus.SERVER_ERROR);
            } finally {
                sending.set(false);
            }
        }
    }

    @Override
    public void close() {
        // 服务退出时停止调度并关闭已认证连接。
        scheduler.shutdownNow();
        senders.shutdownNow();
        groups.values().forEach(group -> group.clients.values().forEach(
                client -> disconnect(client.session, CloseStatus.GOING_AWAY)));
    }
}