package com.mybatis.sql.plugin.core;

import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.ProjectActivity;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 插件启动时自动初始化：
 * 1. 检查 Agent jar 是否存在
 * 2. 启动 SqlReceiver 监听端口
 */
public class PluginStartupActivity implements ProjectActivity {

    private static final Logger LOG = Logger.getInstance(PluginStartupActivity.class);

    @Nullable
    @Override
    public Object execute(@NotNull Project project, @NotNull Continuation<? super Unit> continuation) {
        // 启动 SqlReceiver，等待 Agent 连接
        int port = SqlReceiverHolder.ensureReceiverRunning();
        if (port > 0) {
            LOG.info("MyBatis SQL Receiver started on port: " + port);
        }

        // 检查 Agent jar 是否可找到
        String agentJar = PluginUtil.getAgentCoreJarPath();
        if (agentJar == null) {
            String pluginPath = PluginUtil.getPluginInstallPath();
            LOG.warn("sql-agent.jar not found! Plugin path: " + pluginPath);
            notifyUser(project,
                    "MyBatis SQL Plugin",
                    "未找到 sql-agent.jar\n插件路径: " + pluginPath + "\n请确认该目录下存在 sql-agent.jar",
                    NotificationType.WARNING);
        } else {
            LOG.info("Agent jar found: " + agentJar);
        }

        return Unit.INSTANCE;
    }

    private void notifyUser(Project project, String title, String content, NotificationType type) {
        try {
            NotificationGroupManager.getInstance()
                    .getNotificationGroup("MyBatis SQL")
                    .createNotification(title, content, type)
                    .notify(project);
        } catch (Exception e) {
            // 如果通知组未注册，降级到日志
            LOG.warn(title + ": " + content);
        }
    }
}
