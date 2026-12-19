package com.lenscabin.admin.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class AdminWebConfig implements WebMvcConfigurer {
    private final AdminAuthInterceptor authInterceptor;

    public AdminWebConfig(AdminAuthInterceptor authInterceptor) {
        this.authInterceptor = authInterceptor;
    }

    @Override
        public void addInterceptors(InterceptorRegistry registry) {
            registry.addInterceptor(authInterceptor)
                    .addPathPatterns("/admin/**")
                    .excludePathPatterns(
                            "/admin/store/pos/ai-parse",        // AI 自然语言解析 (login-safe)
                            "/admin/login", "/admin/logout", "/admin/do-login",
                            "/admin/purchase-records", "/admin/purchase-records/**"
                    );
        }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // /admin/admin.css -> /static/admin/admin.css
        registry.addResourceHandler("/admin/admin.css", "/admin/admin/**")
                .addResourceLocations("classpath:/static/admin/");
        registry.addResourceHandler("/admin/css/**")
                .addResourceLocations("classpath:/static/admin/css/");
        registry.addResourceHandler("/admin/js/**")
                .addResourceLocations("classpath:/static/admin/js/");
        // 2026-08-06 reasonix: 默认 /static/** 映射读不到新增子目录资源，注册显式映射
        registry.addResourceHandler("/static/**")
                .addResourceLocations("classpath:/static/");
        // 上传文件(签名/照片): /uploads/** -> ./uploads/ (可 -Dlenscabin.upload.dir 覆盖)
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations("file:" + System.getProperty("lenscabin.upload.dir", "./uploads") + "/");
    }
}
