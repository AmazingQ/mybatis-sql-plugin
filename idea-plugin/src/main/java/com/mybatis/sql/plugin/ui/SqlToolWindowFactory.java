package com.mybatis.sql.plugin.ui;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import org.jetbrains.annotations.NotNull;

/**
 * Tool Window 工厂 - 创建 MyBatis SQL 面板
 */
public class SqlToolWindowFactory implements ToolWindowFactory {

    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        SqlToolWindowPanel panel = new SqlToolWindowPanel(project, toolWindow);
        ContentFactory contentFactory = ContentFactory.getInstance();
        Content content = contentFactory.createContent(panel, "SQL Monitor", false);
        // 面板移除时清理资源
        content.setDisposer(() -> panel.dispose());
        toolWindow.getContentManager().addContent(content);
    }
}
