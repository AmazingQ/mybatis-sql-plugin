package com.mybatis.sql.plugin.core;

import com.intellij.openapi.diagnostic.Logger;
import com.sun.tools.attach.VirtualMachine;

import java.io.File;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Agent 加载器
 * 通过 Attach API 将 sql-agent.jar 注入到目标 Java 进程
 */
public class AgentLoader {

    private static final Logger LOG = Logger.getInstance(AgentLoader.class);

    /** 已连接的进程：pid -> VirtualMachine */
    private static final Map<String, VirtualMachine> connectedVms = new ConcurrentHashMap<>();

    /** Agent jar 路径 */
    private static String agentJarPath;

    /** 上次错误信息 */
    private static String lastError;

    /**
     * 设置 Agent jar 路径
     */
    public static void setAgentJarPath(String path) {
        agentJarPath = path;
        LOG.info("Agent jar path set to: " + path);
    }

    /**
     * 获取上次错误信息
     */
    public static String getLastError() {
        return lastError;
    }

    /**
     * 自动解析 Agent jar 路径
     */
    private static String resolveAgentJar() {
        if (agentJarPath != null && new File(agentJarPath).exists()) {
            return agentJarPath;
        }

        // 尝试常见路径
        String[] candidates = {
            // 开发模式：从项目 build 目录
            "sql-agent/build/libs/sql-agent-1.0.0-SNAPSHOT.jar",
            "sql-agent/build/libs/sql-agent.jar",
            // 插件安装模式：从插件 lib 目录
            "lib/sql-agent.jar",
            "../lib/sql-agent.jar",
            // 用户目录
            System.getProperty("user.home") + "/.mybatis-sql-plugin/sql-agent.jar"
        };

        // 获取项目根路径
        String userDir = System.getProperty("user.dir");
        LOG.info("User dir: " + userDir);

        for (String candidate : candidates) {
            File f = new File(candidate);
            if (!f.isAbsolute() && userDir != null) {
                f = new File(userDir, candidate);
            }
            if (f.exists()) {
                agentJarPath = f.getAbsolutePath();
                LOG.info("Found agent jar at: " + agentJarPath);
                return agentJarPath;
            }
        }

        // 尝试从 classpath 所在目录推断
        try {
            java.security.CodeSource codeSource = AgentLoader.class.getProtectionDomain().getCodeSource();
            if (codeSource != null && codeSource.getLocation() != null) {
                String classPath = codeSource.getLocation().getPath();
                File classDir = new File(classPath).getParentFile();
                while (classDir != null) {
                    File agentJar = new File(classDir, "sql-agent/build/libs/sql-agent-1.0.0-SNAPSHOT.jar");
                    if (agentJar.exists()) {
                        agentJarPath = agentJar.getAbsolutePath();
                        LOG.info("Found agent jar at: " + agentJarPath);
                        return agentJarPath;
                    }
                    classDir = classDir.getParentFile();
                }
            }
        } catch (Exception e) {
            LOG.warn("Failed to resolve agent jar from classpath: " + e.getMessage());
        }

        return null;
    }

    /**
     * 连接到指定 Java 进程并注入 Agent（简化版）
     */
    public static boolean attach(String pid, int port) {
        lastError = null;

        // 解析 Agent jar 路径
        String jarPath = resolveAgentJar();
        if (jarPath == null) {
            String pluginPath = PluginUtil.getPluginInstallPath();
            lastError = "找不到 sql-agent.jar\n插件路径: " + pluginPath;
            LOG.error(lastError);
            return false;
        }

        try {
            LOG.info("Attaching to JVM process: " + pid + ", port: " + port);
            LOG.info("Agent jar: " + jarPath);

            VirtualMachine vm = VirtualMachine.attach(pid);
            connectedVms.put(pid, vm);

            // 加载 Agent jar，传入端口参数
            String args = String.valueOf(port);
            vm.loadAgent(jarPath, args);

            LOG.info("Agent loaded successfully for process: " + pid);
            return true;

        } catch (Exception e) {
            lastError = "Attach 失败: " + e.getMessage();
            LOG.error("Failed to attach to process: " + pid, e);
            connectedVms.remove(pid);
            return false;
        }
    }

    /**
     * 断开与指定进程的连接
     */
    public static void detach(String pid) {
        VirtualMachine vm = connectedVms.remove(pid);
        if (vm != null) {
            try {
                vm.detach();
                LOG.info("Detached from process: " + pid);
            } catch (Exception e) {
                LOG.warn("Error detaching from process: " + pid, e);
            }
        }
    }

    /**
     * 断开所有连接
     */
    public static void detachAll() {
        for (String pid : connectedVms.keySet()) {
            detach(pid);
        }
    }

    /**
     * 检查是否已连接到指定进程
     */
    public static boolean isConnected(String pid) {
        return connectedVms.containsKey(pid);
    }

    /**
     * 获取已连接进程数
     */
    public static int getConnectedCount() {
        return connectedVms.size();
    }
}
