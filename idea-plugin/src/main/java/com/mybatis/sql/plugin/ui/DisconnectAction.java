package com.mybatis.sql.plugin.ui;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.mybatis.sql.plugin.core.AgentLoader;
import org.jetbrains.annotations.NotNull;

/**
 * 断开连接 Action
 */
public class DisconnectAction extends AnAction {

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        if (project == null) return;

        AgentLoader.detachAll();

        if (ConnectAction.getSqlReceiver() != null) {
            ConnectAction.getSqlReceiver().stop();
        }

        Messages.showInfoMessage(project, "已断开所有连接", "断开连接");
    }
}
