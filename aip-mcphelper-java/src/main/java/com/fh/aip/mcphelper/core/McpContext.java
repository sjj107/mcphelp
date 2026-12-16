package com.fh.aip.mcphelper.core;

import java.util.Map;

/**
 * 存储 MCP 调用的上下文
 */
public class McpContext {
    // 线程安全的上下文存储
    private static final ThreadLocal<Map<String,Object>> CONTEXT = new ThreadLocal<>();

    // 设置上下文（反射调用前）
    public static void setContext(Map<String,Object> context) {
        CONTEXT.set(context);
    }

    // 获取当前调用的上下文（工具方法里调用）
    public static Map<String,Object> getContext() {
        return CONTEXT.get();
    }

    public static Object get(String key) {
        if (key == null) {
            return null;
        }
        Map<String,Object> context = getContext();
        if (context == null) {
            return null;
        }
        return context.entrySet().stream()
                .filter(entry -> entry.getKey().equalsIgnoreCase(key))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    public static Object getExact(String key) {
        if (key == null) {
            return null;
        }
        Map<String,Object> context = getContext();
        if (context == null) {
            return null;
        }
        return context.get(key);
    }

    // 清理上下文（必须调用，防止内存泄漏）
    public static void clear() {
        CONTEXT.remove();
    }
}