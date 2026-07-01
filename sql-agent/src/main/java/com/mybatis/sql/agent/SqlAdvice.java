package com.mybatis.sql.agent;

import net.bytebuddy.asm.Advice;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.Collection;
import java.util.Date;
import java.util.List;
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
    public static void onEnter(@Advice.This Object executor,
                               @Advice.Origin String methodName,
                               @Advice.AllArguments Object[] args) {
        try {
            if (args == null || args.length < 1) {
                return;
            }

            // args[0] = MappedStatement, args[1] = parameter object
            Object mappedStatement = args[0];
            Object parameter = args.length > 1 ? args[1] : null;

            // 通过反射获取 MappedStatement.getBoundSql(parameter)
            Method getBoundSql = mappedStatement.getClass().getMethod("getBoundSql", Object.class);
            Object boundSql = getBoundSql.invoke(mappedStatement, parameter);

            // 获取 SQL 字符串（MyBatis 已将 #{} 替换为 ?）
            Method getSql = boundSql.getClass().getMethod("getSql");
            String sql = (String) getSql.invoke(boundSql);

            // 获取 MappedStatement 的 id
            Method getId = mappedStatement.getClass().getMethod("getId");
            String mapperId = (String) getId.invoke(mappedStatement);

            // 构建完整 SQL（将 ? 替换为实际参数值）
            String fullSql = buildFullSql(sql, boundSql, parameter);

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
     * 构建完整 SQL：将 ? 占位符替换为实际参数值
     * 使用 MyBatis MetaObject 进行参数解析，支持所有参数类型
     */
    public static String buildFullSql(String sql, Object boundSql, Object parameter) {
        try {
            // 获取 ParameterMapping 列表
            Method getParameterMappings = boundSql.getClass().getMethod("getParameterMappings");
            Object[] parameterMappings = (Object[]) getParameterMappings.invoke(boundSql);

            if (parameterMappings == null || parameterMappings.length == 0) {
                return sql;
            }

            // 使用 MyBatis MetaObject 包装参数对象（支持 Map、POJO、嵌套属性等）
            Object metaObject = createMetaObject(boundSql, parameter);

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

                    if (paramIndex < parameterMappings.length) {
                        Object mapping = parameterMappings[paramIndex];
                        String property = getMappingProperty(mapping);
                        Object value = resolveParameterValue(metaObject, boundSql, parameter, property);
                        result.append(formatValue(value));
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
     * 通过 MyBatis Configuration.newMetaObject() 创建 MetaObject
     * MetaObject 能正确处理 Map、POJO、嵌套属性、TypeHandler 等
     */
    private static Object createMetaObject(Object boundSql, Object parameter) {
        if (parameter == null) return null;
        try {
            // BoundSql.getConfiguration() 或 MappedStatement 中获取 Configuration
            // 尝试从 boundSql 中获取 configuration 字段
            Object configuration = getFieldValue(boundSql, "configuration");
            if (configuration == null) return null;

            Method newMetaObject = configuration.getClass().getMethod("newMetaObject", Object.class);
            return newMetaObject.invoke(configuration, parameter);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 解析参数值：优先使用 MetaObject，降级使用反射
     */
    private static Object resolveParameterValue(Object metaObject, Object boundSql,
                                                 Object parameter, String property) {
        // 1. 优先通过 MetaObject 获取（MyBatis 原生方式，支持所有场景）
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

        // 2. 检查 additionalParameters（foreach 中的 item、index、__frch_* 等）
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

        // 3. 降级：手动从参数对象中提取
        if (parameter == null) return null;

        try {
            // Map 参数（@Param 多参数情况）
            if (parameter instanceof Map) {
                Object val = ((Map<?, ?>) parameter).get(property);
                if (val != null) return val;
                // 尝试带 param1/param2 前缀
                return null;
            }
            // POJO 参数
            return getFieldValue(parameter, property);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 获取 ParameterMapping 的 property 名称
     */
    private static String getMappingProperty(Object mapping) {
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
    private static java.lang.reflect.Field findFieldInHierarchy(Class<?> clazz, String name) {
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

    private static String formatCollection(Collection<?> collection) {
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

    private static String formatArray(Object array) {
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
