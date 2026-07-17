package com.mybatis.sql.agent;

import net.bytebuddy.asm.Advice;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.Collection;
import java.util.Date;
import java.util.Map;

/**
 * ByteBuddy Advice - 注入到 MyBatis Executor 的 query/update 方法中
 * 提取 BoundSql 中的完整 SQL（含参数值填充）并回传给 IDEA 插件
 * <p>
 * 注意：所有被 Advice 方法调用的方法必须为 public static，
 * 因为代码会被内联到目标类中，目标类无法访问 SqlAdvice 的私有方法。
 */
public class SqlAdvice {

    @Advice.OnMethodEnter
    public static void onEnter(@Advice.This Object handler,
                               @Advice.Origin String methodName,
                               @Advice.AllArguments Object[] args) {
        try {
            // handler = BaseStatementHandler 的子类（PreparedStatementHandler / SimpleStatementHandler 等）
            // 从 handler 获取 BoundSql（已经过所有拦截器处理，包含租户、分页等修改）
            Method getBoundSql = handler.getClass().getMethod("getBoundSql");
            Object boundSql = getBoundSql.invoke(handler);
            if (boundSql == null) return;

            // 获取 SQL 字符串（包含拦截器添加的条件，如 tenant_id = 10010）
            Method getSql = boundSql.getClass().getMethod("getSql");
            String sql = (String) getSql.invoke(boundSql);
            if (sql == null || sql.isEmpty()) return;

            // 从 handler 获取 MappedStatement（通过反射访问内部字段）
            String mapperId = resolveMapperId(handler);

            // 从 boundSql 获取参数对象
            Method getParameterObject = boundSql.getClass().getMethod("getParameterObject");
            Object parameter = getParameterObject.invoke(boundSql);

            // 从 handler 获取 Configuration（用于创建 MetaObject 解析参数）
            Object configuration = resolveConfiguration(handler);

            // 构建完整 SQL（将 ? 替换为实际参数值）
            String fullSql = buildFullSql(sql, boundSql, parameter, configuration);

            // 构造事件并发送
            SqlEvent event = new SqlEvent(
                    mapperId,
                    fullSql,
                    sql,
                    System.currentTimeMillis()
            );
            SqlSender.send(event);

        } catch (Exception e) {
            System.err.println("[MyBatisSqlAgent] Error capturing SQL: " + e);
        }
    }

    /**
     * 从 StatementHandler 中解析 MappedStatement ID
     * BaseStatementHandler → mappedStatement → id
     */
    public static String resolveMapperId(Object handler) {
        try {
            // handler 是 BaseStatementHandler 的子类（PreparedStatementHandler 等）
            // mappedStatement 字段直接在 BaseStatementHandler 上
            Object ms = getFieldValue(handler, "mappedStatement");
            if (ms != null) {
                Method getId = ms.getClass().getMethod("getId");
                return (String) getId.invoke(ms);
            }
        } catch (Exception ignored) {
        }
        return "unknown";
    }

    /**
     * 构建完整 SQL：将 ? 占位符替换为实际参数值
     * 使用 MyBatis MetaObject 进行参数解析，支持所有参数类型
     */
    public static String buildFullSql(String sql, Object boundSql, Object parameter, Object configuration) {
        try {
            // 获取 ParameterMapping 列表（返回的是 List<ParameterMapping>，不是数组）
            Method getParameterMappings = boundSql.getClass().getMethod("getParameterMappings");
            Object parameterMappingsObj = getParameterMappings.invoke(boundSql);

            java.util.List<?> parameterMappings;
            if (parameterMappingsObj instanceof java.util.List) {
                parameterMappings = (java.util.List<?>) parameterMappingsObj;
            } else if (parameterMappingsObj instanceof Object[]) {
                parameterMappings = java.util.Arrays.asList((Object[]) parameterMappingsObj);
            } else {
                return sql;
            }

            if (parameterMappings.isEmpty()) {
                return sql;
            }

            // 使用 MyBatis MetaObject 包装参数对象（支持 Map、POJO、嵌套属性等）
            Object metaObject = createMetaObject(configuration, parameter);

            // 逐个替换 ? 占位符
            StringBuilder result = new StringBuilder();
            int paramIndex = 0;
            int i = 0;

            while (i < sql.length()) {
                char c = sql.charAt(i);

                // 跳过字符串字面量（单引号内）
                if (c == '\'') {
                    result.append(c);
                    i++;
                    while (i < sql.length()) {
                        char sc = sql.charAt(i);
                        result.append(sc);
                        if (sc == '\'') {
                            // 检查转义的单引号 ''
                            if (i + 1 < sql.length() && sql.charAt(i + 1) == '\'') {
                                result.append('\'');
                                i += 2;
                            } else {
                                i++;
                                break;
                            }
                        } else {
                            i++;
                        }
                    }
                    continue;
                }

                // 处理 ? 占位符
                if (c == '?') {
                    // 排除 PostgreSQL 的 ?? 操作符
                    if (i + 1 < sql.length() && sql.charAt(i + 1) == '?') {
                        result.append("??");
                        i += 2;
                        continue;
                    }

                    if (paramIndex < parameterMappings.size()) {
                        Object mapping = parameterMappings.get(paramIndex);
                        String property = getMappingProperty(mapping);
                        Object value = resolveParameterValue(metaObject, boundSql, parameter, property);
                        // null 值处理：= NULL → IS NULL，!= NULL → IS NOT NULL
                        if (value == null) {
                            String current = result.toString();
                            if (current.endsWith("=")) {
                                result.setLength(current.length() - 1);
                                result.append("IS NULL");
                            } else if (current.endsWith("!=") || current.endsWith("<>")) {
                                int cutLen = current.endsWith("!=") ? 2 : 2;
                                result.setLength(current.length() - cutLen);
                                result.append("IS NOT NULL");
                            } else {
                                result.append("NULL");
                            }
                        } else {
                            result.append(formatValue(value));
                        }
                        paramIndex++;
                    } else {
                        result.append('?');
                    }
                    i++;
                } else {
                    result.append(c);
                    i++;
                }
            }

            return result.toString();
        } catch (Exception e) {
            System.err.println("[MyBatisSqlAgent] buildFullSql error: " + e);
            return sql;
        }
    }

    /**
     * 从 StatementHandler 中解析 Configuration
     * BaseStatementHandler → mappedStatement → configuration
     */
    public static Object resolveConfiguration(Object handler) {
        try {
            Object ms = getFieldValue(handler, "mappedStatement");
            if (ms != null) {
                return getFieldValue(ms, "configuration");
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /**
     * 通过 MyBatis Configuration.newMetaObject() 创建 MetaObject
     * MetaObject 能正确处理 Map、POJO、嵌套属性、TypeHandler 等
     */
    public static Object createMetaObject(Object configuration, Object parameter) {
        if (parameter == null || configuration == null) return null;
        try {
            Method newMetaObject = configuration.getClass().getMethod("newMetaObject", Object.class);
            return newMetaObject.invoke(configuration, parameter);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 解析参数值：优先检查 additionalParameters（拦截器添加的值），再用 MetaObject
     */
    public static Object resolveParameterValue(Object metaObject, Object boundSql,
                                                 Object parameter, String property) {
        // 1. 优先检查 additionalParameters（拦截器添加的租户、分页等参数）
        try {
            Method hasAdditionalParameter = boundSql.getClass()
                    .getMethod("hasAdditionalParameter", String.class);
            if ((Boolean) hasAdditionalParameter.invoke(boundSql, property)) {
                Method getAdditionalParameter = boundSql.getClass()
                        .getMethod("getAdditionalParameter", String.class);
                return getAdditionalParameter.invoke(boundSql, property);
            }
        } catch (Exception ignored) {
        }

        // 2. 简单类型参数直接返回（如 findById(Long id)，parameter 就是 Long 值本身）
        if (parameter != null && isSimpleType(parameter)) {
            // property 为 "_parameter" / "value" 或与参数名匹配时，直接返回参数值
            if ("_parameter".equals(property) || "value".equals(property)
                    || property == null || property.isEmpty()) {
                return parameter;
            }
            // property 名不为空但参数是简单类型，参数本身就是该字段的值
            return parameter;
        }

        // 3. 通过 MetaObject 获取（MyBatis 原生方式，支持 Map、POJO、嵌套属性）
        if (metaObject != null) {
            try {
                Method hasGetter = metaObject.getClass().getMethod("hasGetter", String.class);
                if ((Boolean) hasGetter.invoke(metaObject, property)) {
                    Method getValue = metaObject.getClass().getMethod("getValue", String.class);
                    return getValue.invoke(metaObject, property);
                }
            } catch (Exception ignored) {
            }
        }

        // 4. 降级：手动从参数对象中提取
        if (parameter == null) return null;

        try {
            // Map 参数（@Param 多参数情况）
            if (parameter instanceof Map) {
                return ((Map<?, ?>) parameter).get(property);
            }
            // POJO 参数
            return getFieldValue(parameter, property);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 判断参数是否为简单类型（Number、String、Boolean、Character、Date 等）
     */
    public static boolean isSimpleType(Object obj) {
        return obj instanceof Number
                || obj instanceof String
                || obj instanceof Boolean
                || obj instanceof Character
                || obj instanceof Date
                || obj.getClass().isPrimitive();
    }

    /**
     * 获取 ParameterMapping 的 property 名称
     */
    public static String getMappingProperty(Object mapping) {
        try {
            Method getProperty = mapping.getClass().getMethod("getProperty");
            return (String) getProperty.invoke(mapping);
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 通过反射获取对象字段值（支持嵌套属性如 user.name）
     */
    public static Object getFieldValue(Object obj, String fieldName) {
        if (obj == null || fieldName == null) return null;
        try {
            String[] parts = fieldName.split("\\.");
            Object current = obj;
            for (String part : parts) {
                if (current == null) return null;
                // 先尝试 getDeclaredField
                try {
                    java.lang.reflect.Field field = current.getClass().getDeclaredField(part);
                    field.setAccessible(true);
                    current = field.get(current);
                } catch (NoSuchFieldException nsfe) {
                    // 尝试父类字段
                    java.lang.reflect.Field field = findFieldInHierarchy(current.getClass(), part);
                    if (field != null) {
                        field.setAccessible(true);
                        current = field.get(current);
                    } else {
                        return null;
                    }
                }
            }
            return current;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 在类继承链中查找字段
     */
    public static java.lang.reflect.Field findFieldInHierarchy(Class<?> clazz, String name) {
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException e) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    /**
     * 格式化参数值为 SQL 字面量
     */
    public static String formatValue(Object value) {
        if (value == null) {
            return "NULL";
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        if (value instanceof Date) {
            return "'" + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format((Date) value) + "'";
        }
        if (value instanceof String) {
            return "'" + ((String) value).replace("'", "''") + "'";
        }
        if (value instanceof Character) {
            return "'" + value + "'";
        }
        // 集合类型
        if (value instanceof Collection) {
            return formatCollection((Collection<?>) value);
        }
        if (value.getClass().isArray()) {
            return formatArray(value);
        }
        // 其他类型（如枚举）使用 toString
        return "'" + value.toString().replace("'", "''") + "'";
    }

    public static String formatCollection(Collection<?> collection) {
        StringBuilder sb = new StringBuilder("(");
        boolean first = true;
        for (Object item : collection) {
            if (!first) sb.append(", ");
            sb.append(formatValue(item));
            first = false;
        }
        sb.append(")");
        return sb.toString();
    }

    public static String formatArray(Object array) {
        StringBuilder sb = new StringBuilder("(");
        int length = Array.getLength(array);
        for (int i = 0; i < length; i++) {
            if (i > 0) sb.append(", ");
            sb.append(formatValue(Array.get(array, i)));
        }
        sb.append(")");
        return sb.toString();
    }
}
