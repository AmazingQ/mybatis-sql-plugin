package com.mybatis.sql.plugin.core;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * 插件持久化配置
 * 通过 IDEA Settings 持久化存储端口等用户配置
 */
@State(
        name = "MyBatisSqlPluginConfig",
        storages = @Storage("mybatis-sql-plugin.xml")
)
public class SqlPluginConfig implements PersistentStateComponent<SqlPluginConfig.State> {

    public static final int DEFAULT_PORT = 19527;

    private State myState = new State();

    public static SqlPluginConfig getInstance() {
        return ApplicationManager.getApplication().getService(SqlPluginConfig.class);
    }

    @Override
    public @Nullable State getState() {
        return myState;
    }

    @Override
    public void loadState(@NotNull State state) {
        myState = state;
    }

    public int getPort() {
        return myState.port;
    }

    public void setPort(int port) {
        myState.port = port;
    }

    public static class State {
        public int port = DEFAULT_PORT;
    }
}
