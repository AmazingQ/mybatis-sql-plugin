package com.mybatis.sql.plugin.model;

import com.google.gson.Gson;

/**
 * SQL 事件数据模型（与 sql-agent 模块共享结构）
 */
public class SqlEvent {

    private static final Gson GSON = new Gson();

    private String mapperId;
    private String fullSql;
    private String rawSql;
    private long timestamp;

    /** 目标进程 PID */
    private String pid;

    /** 目标进程名称 */
    private String processName;

    /** Agent 版本号 */
    private String agentVersion;

    public SqlEvent() {
    }

    public SqlEvent(String mapperId, String fullSql, String rawSql, long timestamp) {
        this.mapperId = mapperId;
        this.fullSql = fullSql;
        this.rawSql = rawSql;
        this.timestamp = timestamp;
    }

    public String getPid() {
        return pid;
    }

    public String getProcessName() {
        return processName;
    }

    public String getAgentVersion() {
        return agentVersion;
    }

    public String getMapperId() {
        return mapperId;
    }

    public String getFullSql() {
        return fullSql;
    }

    public String getRawSql() {
        return rawSql;
    }

    public long getTimestamp() {
        return timestamp;
    }

    /**
     * 从 Mapper ID 中提取类名
     * 如 com.example.mapper.UserMapper.selectById -> UserMapper
     */
    public String getMapperClassName() {
        if (mapperId == null) return "";
        String[] parts = mapperId.split("\\.");
        if (parts.length >= 2) {
            return parts[parts.length - 2];
        }
        return mapperId;
    }

    /**
     * 从 Mapper ID 中提取方法名
     * 如 com.example.mapper.UserMapper.selectById -> selectById
     */
    public String getMethodName() {
        if (mapperId == null) return "";
        int lastDot = mapperId.lastIndexOf('.');
        return lastDot >= 0 ? mapperId.substring(lastDot + 1) : mapperId;
    }

    public String toJson() {
        return GSON.toJson(this);
    }

    public static SqlEvent fromJson(String json) {
        return GSON.fromJson(json, SqlEvent.class);
    }
}
