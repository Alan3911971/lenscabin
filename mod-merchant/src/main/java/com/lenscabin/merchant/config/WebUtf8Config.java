package com.lenscabin.merchant.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 全局响应字符集统一 UTF-8
 *
 * 修复 /merchant/api/ai/member 等 REST 接口响应里中文字段被 GBK 错误编码
 * （前端拿到 phone=\uff1f 这种乱码）。Spring Boot 默认 StringHttpMessageConverter
 * 用 ISO-8859-1，要显式改成 UTF-8。
 */
@Configuration
public class WebUtf8Config {

    @Bean
    public StringHttpMessageConverter stringHttpMessageConverter() {
        return new StringHttpMessageConverter(StandardCharsets.UTF_8);
    }

    @Bean
    public MappingJackson2HttpMessageConverter mappingJackson2HttpMessageConverter() {
        MappingJackson2HttpMessageConverter c = new MappingJackson2HttpMessageConverter();
        c.setDefaultCharset(StandardCharsets.UTF_8);
        List<MediaType> supported = new ArrayList<>();
        supported.add(MediaType.APPLICATION_JSON);
        supported.add(new MediaType("application", "*+json", StandardCharsets.UTF_8));
        c.setSupportedMediaTypes(supported);
        return c;
    }
}
