package com.mybatis.sql.plugin.generate;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.*;

/**
 * JSON to Fields 输入对话框
 * 粘贴 JSON 文本，点击确认后解析为 JsonElement 供字段生成使用
 */
public class JsonParseDialog extends DialogWrapper {

    private final JBTextArea textArea;
    private JsonElement parsedJson;

    public JsonParseDialog(Project project) {
        super(project);
        setTitle("JSON to Fields");
        setOKButtonText("生成字段");
        textArea = new JBTextArea(18, 60);
        textArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, JBUI.scale(13)));
        init();
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        JLabel label = new JLabel("粘贴 JSON，确认后将自动在当前类中生成对应字段：");
        panel.add(label, BorderLayout.NORTH);
        panel.add(new JBScrollPane(textArea), BorderLayout.CENTER);
        panel.setPreferredSize(JBUI.size(560, 380));
        return panel;
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return textArea;
    }

    @Override
    protected void doOKAction() {
        String text = textArea.getText().trim();
        if (text.isEmpty()) {
            setErrorText("请输入 JSON");
            return;
        }
        try {
            parsedJson = JsonParser.parseString(text);
        } catch (JsonSyntaxException e) {
            setErrorText("JSON 格式错误: " + e.getMessage());
            return;
        }
        super.doOKAction();
    }

    /**
     * 获取解析后的 JSON（仅在点击确认后有效）
     */
    public JsonElement getParsedJson() {
        return parsedJson;
    }
}
