package com.fh.aip.mcphelper.config;

import cn.hutool.json.JSONNull;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;

/**
 * Jackson 序列化配置
 * <p>
 * MCP schema 获取改为原生 JSON-RPC 后，结果以 Hutool JSONArray/JSONObject 承载，
 * 其中 JSON null 会被 Hutool 存为 {@link JSONNull} 对象；Jackson 默认没有该类型的序列化器，
 * 当工具的 inputSchema.properties.*.default 为 null 时，详情接口响应序列化直接抛
 * HttpMessageConversionException 导致前端获取 Schema 失败。
 * 此处注册序列化器将 JSONNull 输出为字面 null。
 */
@Configuration
public class JacksonConfig {

    @Bean
    public Module hutoolJsonNullModule() {
        SimpleModule module = new SimpleModule();
        module.addSerializer(JSONNull.class, new JsonSerializer<JSONNull>() {
            @Override
            public void serialize(JSONNull value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
                gen.writeNull();
            }
        });
        return module;
    }
}
