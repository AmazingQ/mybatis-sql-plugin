package com.mybatis.sql.agent;

import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.matcher.ElementMatchers;

import java.lang.instrument.Instrumentation;

/**
 * ByteBuddy 拦截器安装器
 * 拦截 BaseStatementHandler.prepare()，此时 BoundSql 已经过所有拦截器处理
 * （包括租户拦截器、分页插件等），能获取最终完整的 SQL
 * 
 * 拦截 BaseStatementHandler 而不是 RoutingStatementHandler，
 * 因为 RoutingStatementHandler 不直接声明 prepare()，而是委托给 delegate，
 * 而 delegate（PreparedStatementHandler/SimpleStatementHandler）都继承自 BaseStatementHandler
 */
public class SqlInterceptor {

    public static void install(Instrumentation inst, int port) {
        new AgentBuilder.Default()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .type(ElementMatchers.nameEndsWith("BaseStatementHandler"))
                .transform((builder, typeDescription, classLoader, module, protectionDomain) ->
                        builder.visit(
                                Advice.to(SqlAdvice.class)
                                        .on(ElementMatchers.named("prepare"))
                        )
                )
                .installOn(inst);

        // 初始化 SqlSender
        SqlSender.init(port);
    }
}
