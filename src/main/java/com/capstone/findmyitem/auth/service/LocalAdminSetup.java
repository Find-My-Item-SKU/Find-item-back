package com.capstone.findmyitem.auth.service;

import com.capstone.findmyitem.common.domain.UserRole;
import com.capstone.findmyitem.user.domain.User;
import com.capstone.findmyitem.user.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Optional first-run bootstrap for a loopback-only H2 simulator, never for deployed databases. */
@Component
@Profile({"preview","campus"})
public class LocalAdminSetup implements ApplicationRunner {
    private final Environment env;
    private final UserRepository users;
    private final PasswordEncoder passwords;

    public LocalAdminSetup(Environment env, UserRepository users, PasswordEncoder passwords) {
        this.env = env;
        this.users = users;
        this.passwords = passwords;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        String password = env.getProperty("CAMPUS_ADMIN_PASSWORD", "");
        if (password.isBlank()) return;
        if (!env.getProperty("spring.datasource.url", "").startsWith("jdbc:h2:") ||
                !"127.0.0.1".equals(env.getProperty("server.address"))) {
            throw new IllegalStateException("Local admin setup requires a loopback H2 profile");
        }
        String email = env.getProperty("CAMPUS_ADMIN_EMAIL", "admin@example.test").strip().toLowerCase(Locale.ROOT);
        if (email.length() > 254 || !email.matches("[^@\\s]+@[^@\\s]+[.][^@\\s]+"))
            throw new IllegalArgumentException("Invalid CAMPUS_ADMIN_EMAIL");
        var existing = users.findByEmailAndDeletedAtIsNull(email);
        if (existing.isPresent() && existing.get().getRole() == UserRole.ADMIN) return;
        if (users.existsByEmail(email))
            throw new IllegalStateException("CAMPUS_ADMIN_EMAIL is already reserved. Choose a different address.");
        if (password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new IllegalArgumentException("CAMPUS_ADMIN_PASSWORD must contain at least 8 characters and at most 72 bytes");
        users.saveAndFlush(new User(email, passwords.encode(password), "교내 관리자", UserRole.ADMIN));
    }
}
