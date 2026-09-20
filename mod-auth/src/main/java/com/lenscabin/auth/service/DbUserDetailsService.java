package com.lenscabin.auth.service;

import com.lenscabin.auth.entity.AuthUser;
import com.lenscabin.auth.repository.AuthUserRepository;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.*;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class DbUserDetailsService implements UserDetailsService {

    private final AuthUserRepository repo;

    public DbUserDetailsService(AuthUserRepository repo) {
        this.repo = repo;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        AuthUser u = repo.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("用户不存在: " + username));
        boolean enabled = "ACTIVE".equals(u.getStatus());
        return new User(u.getUsername(), u.getPassword(), enabled, true, true, true,
                List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }
}
