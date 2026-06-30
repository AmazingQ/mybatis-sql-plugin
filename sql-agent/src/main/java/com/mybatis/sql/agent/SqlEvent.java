package com.mybatis.sql.agent;

import com.google.gson.Gson;

/**
 * SQL 事件数据模型
 */
public class SqlEvent {

    private static final Gson GSON = new Gson();

    /** Mapper 方法全限定名，如 com.example.mapper.UserMapper.selectById */
    private String mapperId;

    /** 替换参数后的完整 SQL */
    private String fullSql;

    /** 原始 SQL 模板（含占位符） */
    private String rawSql;

    /** 捕获时间戳 */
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

    public void setPid(String pid) {
        this.pid = pid;
    }

    public String getProcessName() {
        return processName;
    }

    public void setProcessName(String processName) {
        this.processName = processName;
    }

    public String getAgentVersion() {
        return agentVersion;
    }

    public void setAgentVersion(String agentVersion) {
        this.agentVersion = agentVersion;
    }

    public String getMapperId() {
        return mapperId;
    }

    public void setMapperId(String mapperId) {
        this.mapperId = mapperId;
    }

    public String getFullSql() {
        return fullSql;
    }

    public void setFullSql(String fullSql) {
        this.fullSql = fullSql;
    }

    public String getRawSql() {
        return rawSql;
    }

    public void setRawSql(String rawSql) {
        this.rawSql = rawSql;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    public String toJson() {
        return GSON.toJson(this);
    }

    public static SqlEvent fromJson(String json) {
        return GSON.fromJson(json, SqlEvent.class);
    }
}
