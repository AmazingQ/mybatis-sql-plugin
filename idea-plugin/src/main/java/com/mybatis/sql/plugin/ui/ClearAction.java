package com.mybatis.sql.plugin.ui;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.content.Content;
import org.jetbrains.annotations.NotNull;

/**
 * 清空 SQL 记录 Action
 */
public class ClearAction extends AnAction {

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        if (project == null) return;

        // 清空接收器缓存
        if (ConnectAction.getSqlReceiver() != null) {
            ConnectAction.getSqlReceiver().clearEvents();
        }

        // 清空面板表格
        ToolWindow toolWindow = ToolWindowManager.getInstance(project).getToolWindow("MyBatis SQL");
        if (toolWindow != null) {
            Content content = toolWindow.getContentManager().getContent(0);
            if (content != null && content.getComponent() instanceof SqlToolWindowPanel) {
                ((SqlToolWindowPanel) content.getComponent()).clearTable();
            }
        }
    }
}
