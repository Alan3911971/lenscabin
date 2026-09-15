package com.lenscabin.api.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * API模块 Web 配置
 * - CORS: 允许试镜舱Kiosk跨域访问
 * - 静态资源: 上传文件访问路径
 */
@Configuration
public class ApiWebConfig {

    @Bean
    public WebMvcConfigurer corsConfigurer() {
        return new WebMvcConfigurer() {
            @Override
            public void addCorsMappings(CorsRegistry registry) {
                registry.addMapping("/api/**")
                        .allowedOriginPatterns("*")
                        .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                        .allowedHeaders("*")
                        .allowCredentials(true);
            }

            @Override
            public void addResourceHandlers(ResourceHandlerRegistry registry) {
                // 上传文件: /uploads/** -> ./uploads/ (可 -Dlenscabin.upload.dir 覆盖)
                registry.addResourceHandler("/uploads/**")
                        .addResourceLocations("file:" + System.getProperty("lenscabin.upload.dir", "./uploads") + "/");
            }
        };
    }
}
