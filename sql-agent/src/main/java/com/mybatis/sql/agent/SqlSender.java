package com.mybatis.sql.agent;

import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * SQL 事件发送器
 * 通过 Socket 将捕获的 SQL 发送给 IDEA 插件
 */
public class SqlSender {

    private static volatile Socket socket;
    private static volatile OutputStream outputStream;
    private static int targetPort;

    public static void init(int port) {
        targetPort = port;
        connect();
    }

    private static void connect() {
        try {
            socket = new Socket("127.0.0.1", targetPort);
            outputStream = socket.getOutputStream();
            System.out.println("[MyBatisSqlAgent] Connected to IDEA plugin on port: " + targetPort);
        } catch (Exception e) {
            System.err.println("[MyBatisSqlAgent] Failed to connect to IDEA plugin: " + e.getMessage());
        }
    }

    public static synchronized void send(SqlEvent event) {
        try {
            if (outputStream == null || socket == null || socket.isClosed()) {
                connect();
            }
            if (outputStream == null) {
                return;
            }

            // 注入进程信息和 Agent 版本
            event.setPid(resolvePid());
            event.setProcessName(resolveProcessName());
            event.setAgentVersion(SqlAgent.AGENT_VERSION);

            // 协议：每条消息以 \n 结尾的 JSON
            String json = event.toJson();
            byte[] data = (json + "\n").getBytes(StandardCharsets.UTF_8);
            outputStream.write(data);
            outputStream.flush();

        } catch (Exception e) {
            // 连接断开，重置
            close();
            System.err.println("[MyBatisSqlAgent] Send failed, will reconnect: " + e.getMessage());
        }
    }

    /**
     * 获取当前进程 PID（兼容 Java 8）
     */
    private static String resolvePid() {
        try {
            // RuntimeMXBean.getName() 返回 "pid@hostname"
            String name = ManagementFactory.getRuntimeMXBean().getName();
            return name.split("@")[0];
        } catch (Exception e) {
            return "unknown";
        }
    }

    /**
     * 解析当前进程名称（兼容 Java 8）
     */
    private static String resolveProcessName() {
        try {
            String cmd = System.getProperty("sun.java.command");
            if (cmd != null && !cmd.isEmpty()) {
                // 取主类名（去掉参数）
                return cmd.split("\\s+")[0];
            }
        } catch (Exception ignored) {
        }
        return "unknown";
    }

    private static void close() {
        try {
            if (outputStream != null) outputStream.close();
            if (socket != null) socket.close();
        } catch (Exception ignored) {
        }
        outputStream = null;
        socket = null;
    }
}
