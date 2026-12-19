package com.lenscabin.api.controller;

import com.lenscabin.common.entity.Site;
import com.lenscabin.common.repository.SiteRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import jakarta.servlet.http.HttpServletRequest;

@TestConfiguration
public class TestConfig {
    // 测试配置
}
