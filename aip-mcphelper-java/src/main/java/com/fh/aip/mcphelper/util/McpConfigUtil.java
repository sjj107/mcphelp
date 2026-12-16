package com.fh.aip.mcphelper.util;

import com.fh.aip.mcphelper.core.McpContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Properties;

public class McpConfigUtil {

    private static final Logger LOG = LoggerFactory.getLogger(McpConfigUtil.class);
    /**
     * 配置文件
     */
    private static final String CONFIG_PROPERTIES = "config.properties";

    private static final Properties PROPERTIES = new Properties();

    static {
        try (InputStreamReader inputStreamReader = new InputStreamReader(
                Objects.requireNonNull(Thread.currentThread().getContextClassLoader().getResourceAsStream(CONFIG_PROPERTIES)), StandardCharsets.UTF_8)) {
            PROPERTIES.load(inputStreamReader);
        } catch (IOException e) {
            LOG.error("配置文件加载失败", e);
            throw new RuntimeException("配置文件加载失败", e);
        }
    }

    /**
     * 获取配置信息.
     *
     * @param key 参数
     * @return 值
     */
    public static Object getProperty(String key) {
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException(String.format("参数【%s】不能为空!", key));
        }
        key = key.trim();
        String envValue = System.getenv(key);
        if (envValue != null && !envValue.isEmpty()) {
            return envValue;
        }
        Object ctxValue = McpContext.get(key);
        if (ctxValue != null) {
            return ctxValue;
        }
        return PROPERTIES.getProperty(key);
    }

    /**
     * 获取配置信息以String格式返回
     *
     * @param key 参数
     * @return 值
     */
    public static String getPropertyString(String key) {
        Object obj = getProperty(key);
        return (obj == null) ? null : obj.toString();
    }

}
