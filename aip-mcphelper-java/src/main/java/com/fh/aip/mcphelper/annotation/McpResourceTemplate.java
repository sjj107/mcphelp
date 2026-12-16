package com.fh.aip.mcphelper.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记MCP resource资源的注解
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface McpResourceTemplate {
    /**
     * 唯一标识符
     */
    String uriTemplate();

    /**
     * 名称
     */
    String name();

    /**
     * 标题
     */
    String title() default "";

    /**
     * 描述
     */
    String description();

    /**
     * MIME类型
     */
    String mimeType();
}
