package com.mybatis.sql.plugin.core;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.ProjectActivity;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;

/**
 * 插件启动时自动初始化 Agent jar 路径
 */
public class PluginStartupActivity implements ProjectActivity {

    private static final Logger LOG = Logger.getInstance(PluginStartupActivity.class);

    @Nullable
    @Override
    public Object execute(@NotNull Project project, @NotNull Continuation<? super Unit> continuation) {
        initializeAgentPath(project);
        return Unit.INSTANCE;
    }

    private void initializeAgentPath(Project project) {
        // 尝试从项目目录查找 Agent jar
        String projectPath = project.getBasePath();
        if (projectPath != null) {
            // 开发模式：从项目目录查找
            File devJar = new File(projectPath, "sql-agent/build/libs/sql-agent-1.0.0-SNAPSHOT.jar");
            if (devJar.exists()) {
                AgentLoader.setAgentJarPath(devJar.getAbsolutePath());
                LOG.info("Agent jar found at: " + devJar.getAbsolutePath());
                return;
            }

            // 尝试不带版本号
            File[] libs = new File(projectPath, "sql-agent/build/libs").listFiles();
            if (libs != null) {
                for (File lib : libs) {
                    if (lib.getName().startsWith("sql-agent") && lib.getName().endsWith(".jar")) {
                        AgentLoader.setAgentJarPath(lib.getAbsolutePath());
                        LOG.info("Agent jar found at: " + lib.getAbsolutePath());
                        return;
                    }
                }
            }
        }

        // 尝试从用户目录查找
        String userHome = System.getProperty("user.home");
        File userJar = new File(userHome, ".mybatis-sql-plugin/sql-agent.jar");
        if (userJar.exists()) {
            AgentLoader.setAgentJarPath(userJar.getAbsolutePath());
            LOG.info("Agent jar found at: " + userJar.getAbsolutePath());
            return;
        }

        LOG.warn("Agent jar not found. Please run: gradle :sql-agent:shadowJar");
    }
}
