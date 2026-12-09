package com.woori.childasset.auth;

import java.nio.charset.StandardCharsets;
import java.util.List;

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
    private static final List<String> DEMO_USER_IDS = List.of(
            "d2be2612-0000-4000-8000-000000000011",
            "d2be2612-0000-4000-8000-000000000012",
            "d2be2612-0000-4000-8000-000000000211",
            "d2be2612-0000-4000-8000-000000000212",
            "d2be2612-0000-4000-8000-000000000311",
            "d2be2612-0000-4000-8000-000000000312",
            "d2be2612-0000-4000-8000-000000000411",
            "d2be2612-0000-4000-8000-000000000412",
            "d2be2612-0000-4000-8000-000000000511",
            "d2be2612-0000-4000-8000-000000000512");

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
        DEMO_USER_IDS.forEach(this::setPasswordIfMissing);
    }

    private void setPasswordIfMissing(String userId) {
        jdbc.sql("""
                UPDATE users SET password_hash = :hash
                WHERE id = :userId AND password_hash IS NULL
                """)
                .param("hash", passwords.encode(demoPassword))
                .param("userId", userId)
                .update();
    }
}
