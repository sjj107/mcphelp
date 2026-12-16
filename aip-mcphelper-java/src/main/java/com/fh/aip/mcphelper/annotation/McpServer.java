package com.fh.aip.mcphelper.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface McpServer {
    String name() default "";

    String endpoint() default "/mcp";

    String description() default "";

    String version() default "1.0.0";

    String type() default "streamableHttp";

    String yapiBaseUrl() default "";

    String yapiApiBaseUrl() default "";
}
