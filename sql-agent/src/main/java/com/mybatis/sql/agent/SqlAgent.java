package com.mybatis.sql.agent;

import java.lang.instrument.Instrumentation;

/**
 * Java Agent 入口类
 * 通过 VirtualMachine.attach() 动态注入到目标 JVM
 */
public class SqlAgent {

    private static volatile boolean installed = false;

    /** Agent 版本号 */
    public static final String AGENT_VERSION = "1.0.0";

    /**
     * agentmain - 通过 Attach API 注入时调用
     */
    public static void agentmain(String agentArgs, Instrumentation inst) {
        if (installed) {
            System.out.println("[MyBatisSqlAgent] Agent already installed, skipping.");
            return;
        }
        install(agentArgs, inst);
    }

    /**
     * premain - 通过 -javaagent 启动时调用（兼容）
     */
    public static void premain(String agentArgs, Instrumentation inst) {
        if (installed) {
            return;
        }
        install(agentArgs, inst);
    }

    private static synchronized void install(String agentArgs, Instrumentation inst) {
        if (installed) {
            return;
        }
        try {
            // 解析参数：格式为 port|pluginPath
            int port = 19527;
            String pluginPath = null;
            if (agentArgs != null && !agentArgs.isEmpty()) {
                String[] parts = agentArgs.split("\\|");
                try {
                    port = Integer.parseInt(parts[0]);
                } catch (NumberFormatException ignored) {
                }
                if (parts.length > 1) {
                    pluginPath = parts[1];
                }
            }

            // 设置插件路径系统属性，供 SqlSender 读取
            if (pluginPath != null) {
                System.setProperty("mybatis.sql.plugin.path", pluginPath);
            }

            System.out.println("[MyBatisSqlAgent] Installing agent v" + AGENT_VERSION
                    + ", reporting to port: " + port);

            // 使用 ByteBuddy 拦截 MyBatis BaseExecutor
            SqlInterceptor.install(inst, port);

            installed = true;
            System.out.println("[MyBatisSqlAgent] Agent v" + AGENT_VERSION + " installed successfully.");
        } catch (Exception e) {
            System.err.println("[MyBatisSqlAgent] Failed to install agent: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
