package com.lenscabin.site;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@ComponentScan(basePackages = {"com.lenscabin"})
@EntityScan(basePackages = {"com.lenscabin.common.entity", "com.lenscabin.common.audit"})
@EnableJpaRepositories(basePackages = {"com.lenscabin.common.repository"})
public class SiteFrontendApplication {
    public static void main(String[] args) {
        SpringApplication.run(SiteFrontendApplication.class, args);
    }
}
