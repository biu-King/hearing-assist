package org.example.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;

/**
 * Jackson 序列化配置。
 *
 * 背景：本项目通过百度语音 SDK 间接依赖了 org.json 20160810 老版本。
 * 该版本的 JSONObject / JSONArray 既未实现 java.util.Map，也没有标准 getter，
 * Jackson 默认会把它当成普通 Bean 序列化，产物形如 {"empty":false}，属于错误结果。
 *
 * 因此这里为这两个类型注册专用序列化器：直接把它们自身的 JSON 文本原样写入响应体，
 * 使 Controller 可以安全地直接返回 JSONObject，无需手工 toString()。
 */
@Configuration
public class JsonConfig {

    /**
     * 注册 org.json.JSONObject / JSONArray 的序列化器。
     * 使用 writeRawValue 直接把合法的 JSON 文本写入输出流，保证结构与内容完全一致。
     */
    @Bean
    public Jackson2ObjectMapperBuilderCustomizer orgJsonSerializerCustomizer() {
        return builder -> {
            builder.serializerByType(JSONObject.class, new JsonSerializer<JSONObject>() {
                @Override
                public void serialize(JSONObject value, JsonGenerator gen,
                                      SerializerProvider serializers) throws IOException {
                    gen.writeRawValue(value.toString());
                }
            });
            builder.serializerByType(JSONArray.class, new JsonSerializer<JSONArray>() {
                @Override
                public void serialize(JSONArray value, JsonGenerator gen,
                                      SerializerProvider serializers) throws IOException {
                    gen.writeRawValue(value.toString());
                }
            });
        };
    }
}