package com.mybatis.sql.agent;

import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.matcher.ElementMatchers;

import java.lang.instrument.Instrumentation;

/**
 * ByteBuddy 拦截器安装器
 * 拦截 MyBatis BaseExecutor 的 query/update 方法，提取完整 SQL
 */
public class SqlInterceptor {

    public static void install(Instrumentation inst, int port) {
        new AgentBuilder.Default()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .type(ElementMatchers.nameEndsWith("BaseExecutor")
                        .or(ElementMatchers.nameEndsWith("CachingExecutor")))
                .transform((builder, typeDescription, classLoader, module, protectionDomain) ->
                        builder.visit(
                                Advice.to(SqlAdvice.class)
                                        .on(ElementMatchers.named("query")
                                                .or(ElementMatchers.named("update"))
                                        )
                        )
                )
                .installOn(inst);

        // 初始化 SqlSender
        SqlSender.init(port);
    }
}
