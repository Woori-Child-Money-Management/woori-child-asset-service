package com.woori.childasset.auth;

import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@Profile({"local", "demo"})
@ConditionalOnProperty(name = "auth.enabled", havingValue = "true")
@ConditionalOnProperty(name = "demo.password.initialize", havingValue = "true", matchIfMissing = true)
class DemoAccountPasswordInitializer implements ApplicationRunner {
    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final String demoPassword;

    DemoAccountPasswordInitializer(JdbcClient jdbc, PasswordEncoder passwords,
                                   @Value("${DEMO_ACCOUNT_PASSWORD}") String demoPassword) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        if (demoPassword.isBlank() || demoPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("DEMO_ACCOUNT_PASSWORD must contain 1 to 72 UTF-8 bytes.");
        }
        this.demoPassword = demoPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        setPasswordIfMissing("standard-be2-mom@example.test");
        setPasswordIfMissing("standard-be2-dad@example.test");
    }

    private void setPasswordIfMissing(String email) {
        jdbc.sql("""
                UPDATE users SET password_hash = :hash
                WHERE email = :email AND password_hash IS NULL
                """)
                .param("hash", passwords.encode(demoPassword))
                .param("email", email)
                .update();
    }
}
