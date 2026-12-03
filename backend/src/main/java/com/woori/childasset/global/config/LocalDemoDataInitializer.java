package com.woori.childasset.global.config;

import java.nio.charset.StandardCharsets;
import javax.sql.DataSource;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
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
public class LocalDemoDataInitializer implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public LocalDemoDataInitializer(DataSource dataSource) {
        jdbc = new JdbcTemplate(dataSource);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }

    @Override
    public void run(ApplicationArguments args) {
        transaction.executeWithoutResult(status -> {
            execute("07-product-catalog.sql");
            execute("08-product-catalog-local-id-optional.sql");
            execute("09-insurance-refund-demo.sql");
            execute("10-demo-recommendation-setup.sql");
            if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT @demo_setup_ready", Boolean.class))) {
                throw new IllegalStateException("Local demo catalog, insurance fixtures, or recommendation policy conflict");
            }
            execute("20-f08-local-goal.sql");
        });
    }

    private void execute(String filename) {
        var resource = new EncodedResource(new ClassPathResource("db/demo/" + filename), StandardCharsets.UTF_8);
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            ScriptUtils.executeSqlScript(connection, resource);
            return null;
        });
    }
}
