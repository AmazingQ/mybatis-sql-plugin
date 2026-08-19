package com.mybatis.sql.plugin.generate;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.intellij.openapi.project.Project;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElementFactory;
import com.intellij.psi.codeStyle.JavaCodeStyleManager;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 根据 JSON 结构生成 Java 字段
 * 支持基本类型推断、嵌套对象（生成静态内部类）、数组（java.util.List）；
 * 字段名与 JSON 键不一致时自动添加 @JsonProperty 注解保留原始名称
 */
public class JsonFieldGenerator {

    private static final String JSON_PROPERTY = "com.fasterxml.jackson.annotation.JsonProperty";

    private static final Set<String> JAVA_KEYWORDS = new HashSet<>(List.of(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
            "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally", "float",
            "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long", "native",
            "new", "package", "private", "protected", "public", "return", "short", "static", "strictfp",
            "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void",
            "volatile", "while", "record", "sealed", "permits", "var", "yield"));

    private JsonFieldGenerator() {
    }

    /**
     * 在目标类中生成 JSON 对应的字段
     *
     * @param targetClass 目标类
     * @param root        解析后的 JSON，根节点为对象或对象数组
     */
    public static void generateFields(PsiClass targetClass, JsonElement root) {
        JsonElement element = root;
        if (element.isJsonArray()) {
            // 根节点为数组时，取第一个对象元素作为结构
            element = firstObject(element.getAsJsonArray());
        }
        if (element == null || !element.isJsonObject()) {
            throw new IllegalArgumentException("JSON 根节点必须是对象（或对象数组）");
        }

        Project project = targetClass.getProject();
        PsiElementFactory factory = JavaPsiFacade.getElementFactory(project);

        List<String> fieldTexts = new ArrayList<>();
        List<String[]> nestedTexts = new ArrayList<>(); // [className, classText]
        Set<String> usedNestedNames = new HashSet<>();
        // 已存在的内部类名记录下来，避免重名
        for (PsiClass inner : targetClass.getInnerClasses()) {
            usedNestedNames.add(inner.getName());
        }

        appendMembers(targetClass, element.getAsJsonObject(), fieldTexts, nestedTexts, usedNestedNames);

        // 写入字段（跳过已存在的同名字段）
        for (String text : fieldTexts) {
            targetClass.add(factory.createFieldFromText(text, targetClass));
        }
        // 写入嵌套类（createClassFromText 返回的是 _Dummy_ 占位类，需取出其中的真实类）
        for (String[] nested : nestedTexts) {
            if (targetClass.findInnerClassByName(nested[0], false) == null) {
                PsiClass dummy = factory.createClassFromText(nested[1], targetClass);
                PsiClass[] innerClasses = dummy.getInnerClasses();
                targetClass.add(innerClasses.length > 0 ? innerClasses[0] : dummy);
            }
        }
        // 将 @JsonProperty 全限定名缩短为短名并自动添加 import
        JavaCodeStyleManager.getInstance(project).shortenClassReferences(targetClass);
    }

    /**
     * 递归生成字段文本和嵌套类文本
     */
    private static void appendMembers(PsiClass owner, JsonObject obj,
                                      List<String> fieldTexts,
                                      List<String[]> nestedTexts,
                                      Set<String> usedNestedNames) {
        Set<String> usedFieldNames = new HashSet<>();
        int index = 0;
        for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
            String fieldName = toIdentifier(entry.getKey(), false);
            if (fieldName == null) {
                fieldName = "field" + index;
            }
            while (usedFieldNames.contains(fieldName)
                    || owner.findFieldByName(fieldName, false) != null) {
                index++;
                fieldName = "field" + index;
            }
            usedFieldNames.add(fieldName);

            String typeText = resolveType(entry.getKey(), entry.getValue(), nestedTexts, usedNestedNames);
            fieldTexts.add(jsonPropertyAnnotation(entry.getKey(), fieldName)
                    + "private " + typeText + " " + fieldName + ";");
            index++;
        }
    }

    /**
     * 根据 JSON 值推断 Java 类型，嵌套对象时顺带生成内部类文本
     */
    private static String resolveType(String key, JsonElement value,
                                      List<String[]> nestedTexts,
                                      Set<String> usedNestedNames) {
        if (value == null || value.isJsonNull()) {
            return "Object";
        }
        if (value.isJsonPrimitive()) {
            JsonPrimitive primitive = value.getAsJsonPrimitive();
            if (primitive.isBoolean()) {
                return "Boolean";
            }
            if (primitive.isString()) {
                return "String";
            }
            return numberType(primitive);
        }
        if (value.isJsonObject()) {
            String className = uniqueClassName(key, usedNestedNames);
            nestedTexts.add(new String[]{className, buildNestedClass(className, value.getAsJsonObject(), nestedTexts, usedNestedNames)});
            return className;
        }
        // 数组：取第一个非 null 元素推断元素类型，嵌套类名使用单数形式（orders -> Order）
        JsonElement item = firstNonNull(value.getAsJsonArray());
        if (item == null || item.isJsonNull()) {
            return "java.util.List<Object>";
        }
        if (item.isJsonObject()) {
            String className = uniqueClassName(singularize(key), usedNestedNames);
            nestedTexts.add(new String[]{className, buildNestedClass(className, item.getAsJsonObject(), nestedTexts, usedNestedNames)});
            return "java.util.List<" + className + ">";
        }
        return "java.util.List<" + resolveType(key, item, nestedTexts, usedNestedNames) + ">";
    }

    /**
     * 递归构建静态内部类源码文本
     */
    private static String buildNestedClass(String className, JsonObject obj,
                                           List<String[]> nestedTexts,
                                           Set<String> usedNestedNames) {
        StringBuilder body = new StringBuilder();
        List<String[]> innerNested = new ArrayList<>();
        Set<String> usedFieldNames = new HashSet<>();
        int index = 0;
        for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
            String fieldName = toIdentifier(entry.getKey(), false);
            if (fieldName == null) {
                fieldName = "field" + index;
            }
            while (usedFieldNames.contains(fieldName)) {
                index++;
                fieldName = "field" + index;
            }
            usedFieldNames.add(fieldName);

            String typeText = resolveType(entry.getKey(), entry.getValue(), innerNested, usedNestedNames);
            body.append("    ").append(jsonPropertyAnnotation(entry.getKey(), fieldName))
                    .append("private ").append(typeText).append(' ').append(fieldName).append(";\n");
            index++;
        }
        for (String[] nested : innerNested) {
            body.append('\n').append(nested[1]).append('\n');
        }
        return "public static class " + className + " {\n" + body + "}";
    }

    /**
     * 推断 JSON 数字类型：Integer / Long / Double
     */
    private static String numberType(JsonPrimitive primitive) {
        try {
            BigDecimal value = primitive.getAsBigDecimal();
            if (value.scale() <= 0) {
                if (value.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) <= 0
                        && value.compareTo(BigDecimal.valueOf(Integer.MIN_VALUE)) >= 0) {
                    return "Integer";
                }
                if (value.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) <= 0
                        && value.compareTo(BigDecimal.valueOf(Long.MIN_VALUE)) >= 0) {
                    return "Long";
                }
            }
            return "Double";
        } catch (NumberFormatException e) {
            return "Double";
        }
    }

    /**
     * 取数组中第一个对象元素
     */
    private static JsonElement firstObject(JsonArray array) {
        for (JsonElement element : array) {
            if (element != null && element.isJsonObject()) {
                return element;
            }
        }
        return null;
    }

    /**
     * 取数组中第一个非 null 元素
     */
    private static JsonElement firstNonNull(JsonArray array) {
        for (JsonElement element : array) {
            if (element != null && !element.isJsonNull()) {
                return element;
            }
        }
        return null;
    }

    /**
     * 生成不重复的嵌套类名（PascalCase）
     */
    private static String uniqueClassName(String key, Set<String> usedNames) {
        String base = toIdentifier(key, true);
        if (base == null) {
            base = "Item";
        }
        String name = base;
        int suffix = 2;
        while (!usedNames.add(name)) {
            name = base + suffix;
            suffix++;
        }
        return name;
    }

    /**
     * 将 JSON key 转换为标准驼峰命名的合法 Java 标识符
     * user-name / user.name / create_time -> userName / createTime；
     * PascalCase 键转小驼峰：FilePlanDetailTemps -> filePlanDetailTemps（缩写词保留，URL -> URL）；
     * pascal=true 时输出 PascalCase（用于类名）；
     * 以数字开头时加 _ 前缀（2bad -> _2bad）；Java 关键字加 _ 前缀（class -> _class）
     *
     * @return 合法标识符；key 中无任何可用字符时返回 null
     */
    private static String toIdentifier(String key, boolean pascal) {
        StringBuilder sb = new StringBuilder();
        boolean upperNext = pascal;
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c == '_') {
                // 下划线作为单词分隔符，转标准驼峰命名
                if (sb.length() > 0) {
                    upperNext = true;
                }
            } else if (Character.isJavaIdentifierPart(c)) {
                sb.append(upperNext ? Character.toUpperCase(c) : c);
                upperNext = false;
            } else {
                // 非法字符作为单词分隔符，下一个字符大写（驼峰化）
                upperNext = sb.length() > 0;
            }
        }
        if (sb.length() == 0) {
            return null;
        }
        if (!Character.isJavaIdentifierStart(sb.charAt(0))) {
            sb.insert(0, '_');
        }
        if (pascal) {
            sb.setCharAt(0, Character.toUpperCase(sb.charAt(0)));
        } else {
            decapitalize(sb);
        }
        String identifier = sb.toString();
        if (JAVA_KEYWORDS.contains(identifier)) {
            identifier = "_" + identifier;
        }
        return identifier;
    }

    /**
     * 首字母小写（JavaBeans 规则）：前两个字符均大写时保持原样（URL -> URL），
     * 否则首字母小写（FilePlanDetailTemps -> filePlanDetailTemps）
     */
    private static void decapitalize(StringBuilder sb) {
        if (sb.length() == 0) {
            return;
        }
        if (sb.length() > 1
                && Character.isUpperCase(sb.charAt(0))
                && Character.isUpperCase(sb.charAt(1))) {
            return;
        }
        sb.setCharAt(0, Character.toLowerCase(sb.charAt(0)));
    }

    /**
     * 字段名与 JSON 键不一致时生成 @JsonProperty 注解（保留原始名称），一致时返回空串
     */
    private static String jsonPropertyAnnotation(String key, String fieldName) {
        if (key.equals(fieldName)) {
            return "";
        }
        return "@" + JSON_PROPERTY + "(\"" + escapeJsonString(key) + "\")\n    ";
    }

    /**
     * 转义注解字符串中的反斜杠和双引号
     */
    private static String escapeJsonString(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /**
     * 简单单数化：以 s 结尾且非 ss 结尾时去掉末尾 s（orders -> order）
     */
    private static String singularize(String key) {
        if (key.length() > 2 && key.endsWith("s") && !key.endsWith("ss")) {
            return key.substring(0, key.length() - 1);
        }
        return key;
    }
}
