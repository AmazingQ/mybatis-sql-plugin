package com.mybatis.sql.plugin.core;

import com.intellij.execution.Executor;
import com.intellij.execution.configurations.JavaParameters;
import com.intellij.execution.configurations.ParametersList;
import com.intellij.execution.configurations.RunProfile;
import com.intellij.execution.runners.JavaProgramPatcher;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.projectRoots.JavaSdk;
import com.intellij.openapi.projectRoots.JavaSdkVersion;
import com.intellij.openapi.projectRoots.Sdk;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Java 程序启动前自动注入 -javaagent 参数。
 * <p>
 * 通过 IDEA 的 java.programPatcher 扩展点，在每次运行 Java 程序时
 * 自动将 sql-agent 注入到目标 JVM，实现零操作捕获 SQL。
 */
public class SqlProgramPatcher extends JavaProgramPatcher {

    private static final Logger LOG = Logger.getInstance(SqlProgramPatcher.class);

    /** JDK 17+ 需要添加的 --add-opens 参数（ByteBuddy 需要访问内部 API） */
    private static final List<String> ADD_OPENS = List.of(
            "--add-opens=java.base/java.lang=ALL-UNNAMED",
            "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED"
    );

    @Override
    public void patchJavaParameters(@NotNull Executor executor,
                                    @NotNull RunProfile configuration,
                                    @NotNull JavaParameters javaParameters) {
        LOG.info("SqlProgramPatcher invoked for: " + configuration.getClass().getSimpleName());

        // 1. 获取 agent jar 包路径
        String agentCoreJarPath = PluginUtil.getAgentCoreJarPath();
        if (agentCoreJarPath == null) {
            String pluginPath = PluginUtil.getPluginInstallPath();
            LOG.warn("sql-agent.jar not found, skipping auto-injection. Plugin path: " + pluginPath);
            notifyAllProjects("MyBatis SQL Agent",
                    "未找到 sql-agent.jar\n插件路径: " + pluginPath,
                    NotificationType.WARNING);
            return;
        }

        // 2. 确保 SqlReceiver 已启动
        int port = SqlReceiverHolder.ensureReceiverRunning();
        if (port <= 0) {
            LOG.warn("SqlReceiver is not running, skipping auto-injection.");
            return;
        }

        ParametersList vmParametersList = javaParameters.getVMParametersList();

        // 3. 解析 JDK 版本
        JavaSdkVersion version = resolveJdkVersion(javaParameters);

        // 4. 拼接 -javaagent 参数
        String agentParameter = "-javaagent:" + agentCoreJarPath + "=" + port;
        LOG.info("JDK version: " + (version != null ? version.getDescription() : "unknown"));
        LOG.info("Agent parameter: " + agentParameter);
        LOG.info("Agent jar exists: " + new java.io.File(agentCoreJarPath).exists());

        // 5. JDK 17+ 需要添加 --add-opens 参数
        if (version != null && version.isAtLeast(JavaSdkVersion.JDK_17)) {
            for (String opens : ADD_OPENS) {
                vmParametersList.addParametersString(opens);
            }
            LOG.info("Added --add-opens for JDK 17+");
        }

        // 6. 注入到 JVM 启动参数
        vmParametersList.add(agentParameter);

        LOG.info("Auto-injected sql-agent: " + agentParameter);
//        notifyAllProjects("MyBatis SQL Agent",
//                "已注入 Agent 到 [" + configuration.getClass().getSimpleName() + "]\n"
//                        + "端口: " + port + "  Agent: " + agentCoreJarPath,
//                NotificationType.INFORMATION);
    }

    /**
     * 向所有打开的项目发送通知
     */
    private void notifyAllProjects(String title, String content, NotificationType type) {
        for (Project project : ProjectManager.getInstance().getOpenProjects()) {
            try {
                NotificationGroupManager.getInstance()
                        .getNotificationGroup("MyBatis SQL")
                        .createNotification(title, content, type)
                        .notify(project);
            } catch (Exception e) {
                LOG.debug("Notification failed: " + e.getMessage());
            }
        }
    }

    /**
     * 从 JavaParameters 中解析 JDK 版本
     */
    private JavaSdkVersion resolveJdkVersion(JavaParameters javaParameters) {
        try {
            Sdk jdk = javaParameters.getJdk();
            if (jdk != null && jdk.getSdkType() instanceof JavaSdk) {
                return JavaSdk.getInstance().getVersion(jdk);
            }
        } catch (Exception e) {
            LOG.debug("Failed to resolve JDK version: " + e.getMessage());
        }
        return null;
    }
}
