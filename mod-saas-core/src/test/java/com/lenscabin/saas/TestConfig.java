package com.lenscabin.saas;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@EntityScan(basePackages = {"com.lenscabin.common.entity", "com.lenscabin.common.audit"})
@EnableJpaRepositories(basePackages = {"com.lenscabin.common.repository"})
public class TestConfig {
}
