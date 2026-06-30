package com.mybatis.sql.plugin.ui;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.Project;
import com.mybatis.sql.plugin.core.SqlReceiver;
import org.jetbrains.annotations.NotNull;

/**
 * 连接进程 Action（保留作为兼容，实际逻辑已移至 SqlToolWindowPanel）
 */
public class ConnectAction extends AnAction {

    private static SqlReceiver sqlReceiver;
    private static final int DEFAULT_PORT = 19527;

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        // 逻辑已移至 SqlToolWindowPanel.doConnect()
        // 此 Action 保留用于可能的菜单注册
    }

    public static SqlReceiver getSqlReceiver() {
        return sqlReceiver;
    }

    public static void setSqlReceiver(SqlReceiver receiver) {
        sqlReceiver = receiver;
    }
}
