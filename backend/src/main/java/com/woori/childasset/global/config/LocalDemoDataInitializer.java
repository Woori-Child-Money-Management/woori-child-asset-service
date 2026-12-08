package com.woori.childasset.global.config;

import java.nio.charset.StandardCharsets;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@Profile("local")
@ConditionalOnProperty(name = "demo.data.initialize", havingValue = "true", matchIfMissing = true)
public class LocalDemoDataInitializer implements ApplicationRunner {
    private final ObjectProvider<DataSource> dataSources;
    private final boolean legacyFixturesEnabled;

    public LocalDemoDataInitializer(
            ObjectProvider<DataSource> dataSources,
            @Value("${demo.legacy.fixtures.enabled:true}") boolean legacyFixturesEnabled) {
        this.dataSources = dataSources;
        this.legacyFixturesEnabled = legacyFixturesEnabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        var dataSource = dataSources.getIfAvailable();
        if (dataSource == null) {
            return;
        }
        var jdbc = new JdbcTemplate(dataSource);
        var transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        transaction.executeWithoutResult(status -> {
            if (legacyFixturesEnabled) {
                execute(jdbc, "01-be1-demo-guardians.sql");
            }
            execute(jdbc, "07-product-catalog.sql");
            execute(jdbc, "08-product-catalog-local-id-optional.sql");
            execute(jdbc, "09-insurance-refund-demo.sql");
            execute(jdbc, "10-demo-recommendation-setup.sql");
            if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT @demo_setup_ready", Boolean.class))) {
                throw new IllegalStateException("Local demo catalog, insurance fixtures, or recommendation policy conflict");
            }
            execute(jdbc, "11-insurance-daily-demo.sql");
            if (legacyFixturesEnabled) {
                execute(jdbc, "20-f08-local-goal.sql");
            }
        });
    }

    private void execute(JdbcTemplate jdbc, String filename) {
        var resource = new EncodedResource(new ClassPathResource("db/demo/" + filename), StandardCharsets.UTF_8);
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            ScriptUtils.executeSqlScript(connection, resource);
            return null;
        });
    }
}
