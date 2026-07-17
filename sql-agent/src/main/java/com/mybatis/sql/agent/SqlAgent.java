package com.mybatis.sql.agent;

import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.util.Properties;

/**
 * Java Agent 入口类
 * 通过 -javaagent 或 Attach API 注入到目标 JVM
 */
public class SqlAgent {

    private static volatile boolean installed = false;

    /** Agent 版本号，从构建时生成的属性文件中读取 */
    static final String AGENT_VERSION = loadVersion();

    /**
     * agentmain - 通过 Attach API 注入时调用（兼容）
     */
    public static void agentmain(String agentArgs, Instrumentation inst) {
        if (installed) {
            return;
        }
        install(agentArgs, inst);
    }

    /**
     * premain - 通过 -javaagent 启动时调用（主要入口）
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
            // 解析参数：端口号（-javaagent:agent.jar=port）
            int port = 19527;
            if (agentArgs != null && !agentArgs.isEmpty()) {
                try {
                    port = Integer.parseInt(agentArgs.trim());
                } catch (NumberFormatException ignored) {
                }
            }

            System.out.println("[MyBatisSqlAgent] Installing agent v" + AGENT_VERSION
                    + ", reporting to port: " + port);

            SqlInterceptor.install(inst, port);

            installed = true;
            System.out.println("[MyBatisSqlAgent] Agent v" + AGENT_VERSION + " installed successfully.");
        } catch (Exception e) {
            System.err.println("[MyBatisSqlAgent] Failed to install agent: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * 从 JAR 内的属性文件加载版本号
     */
    private static String loadVersion() {
        try {
            InputStream is = SqlAgent.class.getResourceAsStream("/agent-version.properties");
            if (is != null) {
                Properties props = new Properties();
                props.load(is);
                is.close();
                return props.getProperty("agent.version", "unknown");
            }
        } catch (Exception ignored) {
        }
        return "unknown";
    }
}
