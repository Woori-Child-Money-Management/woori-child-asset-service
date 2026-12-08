package com.woori.childasset.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.woori.childasset.global.config.LocalDemoDataInitializer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;

class DemoInitializationConditionsTests {
    private final ApplicationContextRunner dataContext = new ApplicationContextRunner()
            .withUserConfiguration(LocalDemoDataInitializer.class);
    private final ApplicationContextRunner passwordContext = new ApplicationContextRunner()
            .withUserConfiguration(DemoAccountPasswordInitializer.class)
            .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
            .withBean(PasswordEncoder.class, () -> mock(PasswordEncoder.class))
            .withPropertyValues("DEMO_ACCOUNT_PASSWORD=test-only-password");

    @Test
    void dataInitializationDefaultsToEnabledAndCanBeDisabled() {
        dataContext.withPropertyValues("spring.profiles.active=local")
                .run(context -> assertThat(context).hasSingleBean(LocalDemoDataInitializer.class));
        dataContext.withPropertyValues("spring.profiles.active=local", "demo.data.initialize=true")
                .run(context -> assertThat(context).hasSingleBean(LocalDemoDataInitializer.class));
        dataContext.withPropertyValues("spring.profiles.active=local", "demo.data.initialize=false")
                .run(context -> assertThat(context).doesNotHaveBean(LocalDemoDataInitializer.class));
        dataContext.withPropertyValues("spring.profiles.active=local", "demo.legacy.fixtures.enabled=false")
                .run(context -> assertThat(context).hasSingleBean(LocalDemoDataInitializer.class));
    }

    @Test
    void dataInitializationStillRequiresLocalProfile() {
        dataContext.withPropertyValues("spring.profiles.active=demo", "demo.data.initialize=true")
                .run(context -> assertThat(context).doesNotHaveBean(LocalDemoDataInitializer.class));
    }

    @Test
    void passwordInitializationDefaultsToEnabledAndCanBeDisabled() {
        for (String profile : new String[]{"local", "demo"}) {
            passwordContext.withPropertyValues("spring.profiles.active=" + profile, "auth.enabled=true")
                    .run(context -> assertThat(context).hasSingleBean(DemoAccountPasswordInitializer.class));
            passwordContext.withPropertyValues("spring.profiles.active=" + profile, "auth.enabled=true",
                            "demo.password.initialize=true")
                    .run(context -> assertThat(context).hasSingleBean(DemoAccountPasswordInitializer.class));
            passwordContext.withPropertyValues("spring.profiles.active=" + profile, "auth.enabled=true",
                            "demo.password.initialize=false")
                    .run(context -> assertThat(context).doesNotHaveBean(DemoAccountPasswordInitializer.class));
        }
    }

    @Test
    void passwordInitializationStillRequiresAuthAndSupportedProfile() {
        passwordContext.withPropertyValues("spring.profiles.active=local", "auth.enabled=false",
                        "demo.password.initialize=true")
                .run(context -> assertThat(context).doesNotHaveBean(DemoAccountPasswordInitializer.class));
        passwordContext.withPropertyValues("spring.profiles.active=local", "demo.password.initialize=true")
                .run(context -> assertThat(context).doesNotHaveBean(DemoAccountPasswordInitializer.class));
        passwordContext.withPropertyValues("spring.profiles.active=production", "auth.enabled=true",
                        "demo.password.initialize=true")
                .run(context -> assertThat(context).doesNotHaveBean(DemoAccountPasswordInitializer.class));
    }
}