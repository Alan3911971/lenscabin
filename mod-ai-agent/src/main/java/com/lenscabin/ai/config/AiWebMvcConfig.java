package com.lenscabin.ai.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * AI Agent 静态资源配置
 * 映射上传文件目录为可访问的 URL
 */
@Configuration
public class AiWebMvcConfig implements WebMvcConfigurer {

    private static final Logger log = LoggerFactory.getLogger(AiWebMvcConfig.class);

    @Value("${ai.upload.dir:/opt/lenscabin/uploads/ai}")
    private String uploadDir;

    @Value("${ai.upload.url-prefix:/merchant/ai-files}")
    private String urlPrefix;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // 映射上传文件目录
        String location = "file:" + uploadDir + "/";
        registry.addResourceHandler(urlPrefix + "/**")
                .addResourceLocations(location);
        log.info("AI文件上传静态资源映射: {} -> {}", urlPrefix + "/**", location);
    }
}
