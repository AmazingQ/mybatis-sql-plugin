package com.mybatis.sql.plugin.core;

import com.intellij.openapi.diagnostic.Logger;
import com.mybatis.sql.plugin.model.SqlEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * SQL 接收服务器
 * 在本地启动 Socket Server，接收 Agent 回传的 SQL 事件
 */
public class SqlReceiver {

    private static final Logger LOG = Logger.getInstance(SqlReceiver.class);

    private ServerSocket serverSocket;
    private ExecutorService executor;
    private int port;
    private volatile boolean running = false;

    /** SQL 事件监听器 */
    private final List<Consumer<SqlEvent>> listeners = new CopyOnWriteArrayList<>();

    /** 接收到的 SQL 事件缓存（最近 1000 条） */
    private final List<SqlEvent> eventCache = new CopyOnWriteArrayList<>();
    private static final int MAX_CACHE_SIZE = 1000;

    public SqlReceiver(int port) {
        this.port = port;
    }

    /**
     * 启动 Socket 服务器
     */
    public void start() {
        if (running) {
            return;
        }
        running = true;
        executor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "MyBatisSql-Receiver");
            t.setDaemon(true);
            return t;
        });

        executor.submit(() -> {
            try {
                serverSocket = new ServerSocket(port);
                LOG.info("MyBatis SQL Receiver started on port: " + port);

                while (running) {
                    try {
                        Socket client = serverSocket.accept();
                        LOG.info("Agent connected from: " + client.getRemoteSocketAddress());
                        // 每个连接一个线程处理
                        executor.submit(() -> handleClient(client));
                    } catch (Exception e) {
                        if (running) {
                            LOG.warn("Error accepting connection: " + e.getMessage());
                        }
                    }
                }
            } catch (Exception e) {
                LOG.error("Failed to start SQL receiver on port: " + port, e);
            }
        });
    }

    /**
     * 处理客户端连接，逐行读取 JSON 事件
     */
    private void handleClient(Socket client) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))) {

            String line;
            while (running && (line = reader.readLine()) != null) {
                try {
                    SqlEvent event = SqlEvent.fromJson(line);
                    if (event != null && event.getFullSql() != null) {
                        // 加入缓存
                        addToCache(event);
                        // 通知监听器
                        notifyListeners(event);
                    }
                } catch (Exception e) {
                    LOG.warn("Failed to parse SQL event: " + line, e);
                }
            }
        } catch (Exception e) {
            if (running) {
                LOG.info("Agent disconnected: " + e.getMessage());
            }
        }
    }

    private void addToCache(SqlEvent event) {
        eventCache.add(event);
        // 超过上限时移除最旧的
        while (eventCache.size() > MAX_CACHE_SIZE) {
            eventCache.removeFirst();
        }
    }

    private void notifyListeners(SqlEvent event) {
        for (Consumer<SqlEvent> listener : listeners) {
            try {
                listener.accept(event);
            } catch (Exception e) {
                LOG.warn("Listener error: " + e.getMessage());
            }
        }
    }

    /**
     * 添加 SQL 事件监听器
     */
    public void addListener(Consumer<SqlEvent> listener) {
        listeners.add(listener);
    }

    /**
     * 移除监听器
     */
    public void removeListener(Consumer<SqlEvent> listener) {
        listeners.remove(listener);
    }

    /**
     * 获取所有缓存的 SQL 事件
     */
    public List<SqlEvent> getEvents() {
        return new CopyOnWriteArrayList<>(eventCache);
    }

    /**
     * 清空缓存
     */
    public void clearEvents() {
        eventCache.clear();
    }

    /**
     * 停止服务器
     */
    public void stop() {
        running = false;
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }
        } catch (Exception e) {
            LOG.warn("Error closing server socket: " + e.getMessage());
        }
        if (executor != null) {
            executor.shutdownNow();
        }
        LOG.info("MyBatis SQL Receiver stopped.");
    }

    /**
     * 是否正在运行
     */
    public boolean isRunning() {
        return running;
    }

    /**
     * 获取监听端口
     */
    public int getPort() {
        return port;
    }
}
