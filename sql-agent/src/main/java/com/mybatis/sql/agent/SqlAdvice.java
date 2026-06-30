package com.mybatis.sql.agent;

import net.bytebuddy.asm.Advice;

import java.lang.reflect.Method;

/**
 * ByteBuddy Advice - 注入到 MyBatis Executor 的 query/update 方法中
 * 提取 BoundSql 中的完整 SQL 并回传给 IDEA 插件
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

            // args[0] = MappedStatement
            Object mappedStatement = args[0];
            // args[1] = parameter object (可能不存在，如 update 方法)
            Object parameter = args.length > 1 ? args[1] : null;

            // 通过反射获取 MappedStatement.getBoundSql(parameter)
            Method getBoundSql = mappedStatement.getClass().getMethod("getBoundSql", Object.class);
            Object boundSql = getBoundSql.invoke(mappedStatement, parameter);

            // 获取 SQL 字符串
            Method getSql = boundSql.getClass().getMethod("getSql");
            String sql = (String) getSql.invoke(boundSql);

            // 获取 MappedStatement 的 id
            Method getId = mappedStatement.getClass().getMethod("getId");
            String mapperId = (String) getId.invoke(mappedStatement);

            // 构建完整 SQL（替换参数占位符）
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
            // 静默处理，不影响业务
            System.err.println("[MyBatisSqlAgent] Error capturing SQL: " + e.getMessage());
        }
    }

    /**
     * 构建完整 SQL：将 #{?} 替换为实际参数值
     */
    private static String buildFullSql(String sql, Object boundSql, Object parameter) {
        try {
            // 获取 ParameterMapping 列表
            Method getParameterMappings = boundSql.getClass().getMethod("getParameterMappings");
            Object[] parameterMappings = (Object[]) getParameterMappings.invoke(boundSql);

            if (parameterMappings == null || parameterMappings.length == 0) {
                return sql;
            }

            // 获取 additionalParameters
            Method getAdditionalParameters = boundSql.getClass()
                    .getMethod("getAdditionalParameter", String.class);

            StringBuilder result = new StringBuilder();
            int paramIndex = 0;
            int i = 0;

            while (i < sql.length()) {
                if (i < sql.length() - 1 && sql.charAt(i) == '?' && sql.charAt(i + 1) != '?') {
                    // 找到占位符，替换为参数值
                    if (paramIndex < parameterMappings.length) {
                        Object mapping = parameterMappings[paramIndex];
                        // 获取 property 名称
                        Method getProperty = mapping.getClass().getMethod("getProperty");
                        String property = (String) getProperty.invoke(mapping);

                        Object value = extractParameterValue(boundSql, parameter, property);
                        result.append(formatValue(value));
                        paramIndex++;
                    } else {
                        result.append('?');
                    }
                    i++;
                } else {
                    result.append(sql.charAt(i));
                    i++;
                }
            }

            return result.toString();
        } catch (Exception e) {
            // 降级：返回原始 SQL
            return sql;
        }
    }

    /**
     * 从参数对象中提取指定属性的值
     */
    private static Object extractParameterValue(Object boundSql, Object parameter, String property) {
        try {
            // 先检查 additionalParameters（如 foreach 中的 item、index）
            Method hasAdditionalParameter = boundSql.getClass()
                    .getMethod("hasAdditionalParameter", String.class);
            if ((Boolean) hasAdditionalParameter.invoke(boundSql, property)) {
                Method getAdditionalParameter = boundSql.getClass()
                        .getMethod("getAdditionalParameter", String.class);
                return getAdditionalParameter.invoke(boundSql, property);
            }

            if (parameter == null) {
                return null;
            }

            // 如果参数是 Map（多参数情况）
            if (parameter instanceof java.util.Map) {
                return ((java.util.Map<?, ?>) parameter).get(property);
            }

            // 单参数情况，通过反射获取属性值
            return getFieldValue(parameter, property);

        } catch (Exception e) {
            return "?";
        }
    }

    /**
     * 通过反射获取对象字段值
     */
    private static Object getFieldValue(Object obj, String fieldName) throws Exception {
        // 处理嵌套属性（如 user.name）
        String[] parts = fieldName.split("\\.");
        Object current = obj;
        for (String part : parts) {
            if (current == null) return null;
            java.lang.reflect.Field field = current.getClass().getDeclaredField(part);
            field.setAccessible(true);
            current = field.get(current);
        }
        return current;
    }

    /**
     * 格式化参数值为 SQL 字面量
     */
    private static String formatValue(Object value) {
        if (value == null) {
            return "NULL";
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        // 字符串类型加引号，转义单引号
        return "'" + value.toString().replace("'", "''") + "'";
    }
}
