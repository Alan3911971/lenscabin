package com.lenscabin.merchant;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication(scanBasePackages = "com.lenscabin")
@EntityScan(basePackages = {"com.lenscabin.common.entity", "com.lenscabin.common.audit", "com.lenscabin.ai.entity"})
@EnableJpaRepositories({"com.lenscabin.common.repository", "com.lenscabin.ai.repository"})
@EnableAsync
public class MerchantApplication {
    public static void main(String[] args) {
        SpringApplication.run(MerchantApplication.class, args);
    }
}