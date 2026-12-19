package com.lenscabin.auth.config;

import com.lenscabin.auth.entity.AuthUser;
import com.lenscabin.auth.repository.AuthUserRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
public class DataInitializer {

    @Bean
    CommandLineRunner init(AuthUserRepository repo, PasswordEncoder encoder) {
        return args -> {
            if (repo.findByUsername("admin").isEmpty()) {
                AuthUser admin = new AuthUser();
                admin.setUsername("admin");
                admin.setPassword(encoder.encode("admin123"));
                admin.setNickname("管理员");
                admin.setStatus("ACTIVE");
                repo.save(admin);
                System.out.println("[init] admin/admin123 created");
            }
        };
    }
}
