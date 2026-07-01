package com.mybatis.sql.plugin.core;

import com.intellij.openapi.diagnostic.Logger;
import com.mybatis.sql.plugin.model.SqlEvent;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * SqlReceiver 全局持有者
 * 管理 SqlReceiver 的生命周期，供 SqlProgramPatcher 和 UI 面板共享。
 */
public class SqlReceiverHolder {

    private static final Logger LOG = Logger.getInstance(SqlReceiverHolder.class);

    private static volatile SqlReceiver sqlReceiver;
    private static final List<Consumer<SqlEvent>> globalListeners = new CopyOnWriteArrayList<>();

    /**
     * 确保 SqlReceiver 已启动，返回监听端口。
     * 端口从 SqlPluginConfig 读取，支持用户自定义。
     */
    public static synchronized int ensureReceiverRunning() {
        if (sqlReceiver != null && sqlReceiver.isRunning()) {
            return sqlReceiver.getPort();
        }
        int port = SqlPluginConfig.getInstance().getPort();
        try {
            sqlReceiver = new SqlReceiver(port);
            sqlReceiver.start();
            // 注册全局监听，转发事件给所有订阅者
            sqlReceiver.addListener(event -> {
                for (Consumer<SqlEvent> listener : globalListeners) {
                    try {
                        listener.accept(event);
                    } catch (Exception e) {
                        LOG.warn("Global listener error: " + e.getMessage());
                    }
                }
            });
            LOG.info("SqlReceiver started on port: " + port);
            return sqlReceiver.getPort();
        } catch (Exception e) {
            LOG.error("Failed to start SqlReceiver on port: " + port, e);
            return -1;
        }
    }

    /**
     * 获取 SqlReceiver 实例
     */
    public static SqlReceiver getReceiver() {
        return sqlReceiver;
    }

    /**
     * 添加全局 SQL 事件监听器
     */
    public static void addListener(Consumer<SqlEvent> listener) {
        globalListeners.add(listener);
    }

    /**
     * 移除全局 SQL 事件监听器
     */
    public static void removeListener(Consumer<SqlEvent> listener) {
        globalListeners.remove(listener);
    }

    /**
     * 获取缓存的 SQL 事件
     */
    public static List<SqlEvent> getEvents() {
        if (sqlReceiver != null) {
            return sqlReceiver.getEvents();
        }
        return List.of();
    }

    /**
     * 清空 SQL 事件缓存
     */
    public static void clearEvents() {
        if (sqlReceiver != null) {
            sqlReceiver.clearEvents();
        }
    }

    /**
     * 停止 SqlReceiver
     */
    public static synchronized void stop() {
        if (sqlReceiver != null) {
            sqlReceiver.stop();
            sqlReceiver = null;
            LOG.info("SqlReceiver stopped.");
        }
    }

    /**
     * 是否正在运行
     */
    public static boolean isRunning() {
        return sqlReceiver != null && sqlReceiver.isRunning();
    }
}
