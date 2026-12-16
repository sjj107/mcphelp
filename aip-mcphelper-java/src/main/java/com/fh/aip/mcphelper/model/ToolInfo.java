package com.fh.aip.mcphelper.model;

import io.modelcontextprotocol.spec.McpSchema;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.function.Function;

public class ToolInfo {
    private String name;
    private String description;
    private boolean streamable;
    private Method javaMethod;
    private MethodInfo method;

    private McpSchema.JsonSchema inputSchema;
    private Function<Map<String, Object>, String> executor;

    public ToolInfo() {
    }

    public ToolInfo(String name, String description) {
        this.name = name;
        this.description = description;
    }

    // Getters and Setters
    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isStreamable() {
        return streamable;
    }

    public void setStreamable(boolean streamable) {
        this.streamable = streamable;
    }

    public Method getJavaMethod() {
        return javaMethod;
    }

    public void setJavaMethod(Method javaMethod) {
        this.javaMethod = javaMethod;
    }

    public McpSchema.JsonSchema getInputSchema() {
        return inputSchema;
    }

    public void setInputSchema(McpSchema.JsonSchema inputSchema) {
        this.inputSchema = inputSchema;
    }

    public Function<Map<String, Object>, String> getExecutor() {
        return executor;
    }

    public void setExecutor(Function<Map<String, Object>, String> executor) {
        this.executor = executor;
    }

    public MethodInfo getMethod() {
        return method;
    }

    public void setMethod(MethodInfo method) {
        this.method = method;
    }

    @Override
    public String toString() {
        return "ToolInfo{" +
                "name='" + name + '\'' +
                ", description='" + description + '\'' +
                ", streamable=" + streamable +
                ", javaMethod=" + javaMethod +
                ", method=" + method +
                '}';
    }
}
