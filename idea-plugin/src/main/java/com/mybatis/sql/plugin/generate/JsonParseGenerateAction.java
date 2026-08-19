package com.mybatis.sql.plugin.generate;

import com.google.gson.JsonElement;
import com.intellij.codeInsight.CodeInsightActionHandler;
import com.intellij.codeInsight.TargetElementUtil;
import com.intellij.codeInsight.generation.actions.BaseGenerateAction;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiAnonymousClass;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.codeStyle.CodeStyleManager;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;

/**
 * JSON to Fields Generate 动作
 * 在实体类中通过 Generate 菜单（Alt+Insert / 右键 Generate）打开 JSON 输入框，
 * 确认后自动在类中生成 JSON 对应的字段
 */
public class JsonParseGenerateAction extends BaseGenerateAction {

    public JsonParseGenerateAction() {
        super(new JsonParseHandler());
    }

    @Override
    protected boolean isValidForClass(PsiClass psiClass) {
        // 仅在普通 Java 类（含枚举）中可用，匿名类不可用
        return psiClass != null && !(psiClass instanceof PsiAnonymousClass);
    }

    static class JsonParseHandler implements CodeInsightActionHandler {

        @Override
        public void invoke(@NotNull Project project, @NotNull Editor editor, PsiFile file) {
            // 定位光标所在的类
            PsiElement element = TargetElementUtil.findTargetElement(
                    editor, TargetElementUtil.ELEMENT_NAME_ACCEPTED | TargetElementUtil.REFERENCED_ELEMENT_ACCEPTED);
            PsiClass resolved = element instanceof PsiClass ? (PsiClass) element : null;
            if (resolved == null) {
                resolved = PsiTreeUtil.getParentOfType(
                        file.findElementAt(editor.getCaretModel().getOffset()), PsiClass.class);
            }
            if (resolved == null) {
                return;
            }
            final PsiClass psiClass = resolved;

            JsonParseDialog dialog = new JsonParseDialog(project);
            if (!dialog.showAndGet()) {
                return;
            }
            JsonElement root = dialog.getParsedJson();

            try {
                WriteCommandAction.runWriteCommandAction(project, "JSON to Fields", null, () -> {
                    JsonFieldGenerator.generateFields(psiClass, root);
                    CodeStyleManager.getInstance(project).reformat(psiClass);
                }, file);
            } catch (IllegalArgumentException e) {
                NotificationGroupManager.getInstance()
                        .getNotificationGroup("MyBatis SQL")
                        .createNotification("JSON to Fields", e.getMessage(), NotificationType.WARNING)
                        .notify(project);
            }
        }
    }
}
