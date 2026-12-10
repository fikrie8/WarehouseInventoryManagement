package com.fikrie.warehub.config;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.boot.jpa.EntityManagerFactoryBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

@Configuration
@EnableTransactionManagement
@EnableJpaRepositories(
        basePackages = "com.fikrie.warehub.repository.warehouse",
        entityManagerFactoryRef = "warehouseEntityManagerFactory",
        transactionManagerRef = "warehouseTransactionManager"
)
public class WarehouseDbConfig {

    @Primary
    @Bean
    @ConfigurationProperties("app.datasource.warehouse")
    public DataSourceProperties warehouseDataSourceProperties() {
        return new DataSourceProperties();
    }

    @Primary
    @Bean
    public DataSource warehouseDataSource() {
        DataSourceProperties props = warehouseDataSourceProperties();
        ensureDatabaseExists(props);
        return props.initializeDataSourceBuilder().build();
    }

    private void ensureDatabaseExists(DataSourceProperties props) {
        String targetUrl = props.getUrl();
        // Extract database name (e.g., "warehouse_db" from "jdbc:postgresql://localhost:5432/warehouse_db")
        int dbNameStartIndex = targetUrl.lastIndexOf('/') + 1;
        int dbNameEndIndex = targetUrl.indexOf('?', dbNameStartIndex);
        String dbName;
        if(dbNameEndIndex == -1) {
            dbName = targetUrl.substring(dbNameStartIndex);
        } else {
            dbName = targetUrl.substring(dbNameStartIndex, dbNameEndIndex);
        }

        // Connect to the default "postgres" maintenance database to create target DB if missing
        String adminUrl = targetUrl.substring(0, dbNameStartIndex) + "postgres";

        try (Connection conn = DriverManager.getConnection(adminUrl, props.getUsername(), props.getPassword());
             PreparedStatement checkStmt = conn.prepareStatement("SELECT 1 FROM pg_database WHERE datname = ?")) {
            checkStmt.setString(1, dbName);
            try (ResultSet rs = checkStmt.executeQuery()) {
                if (!rs.next()) {
                    try (Statement createStmt = conn.createStatement()) {
                        // Safe identifier quoting for database name
                        createStmt.executeUpdate("CREATE DATABASE \"" + dbName.replace("\"", "\"\"") + "\"");
                    }
                }
            }
        } catch (Exception e) {
            throw new RuntimeException("Failed to auto-create PostgreSQL database: " + dbName, e);
        }
    }

    @Primary
    @Bean
    public LocalContainerEntityManagerFactoryBean warehouseEntityManagerFactory(
            EntityManagerFactoryBuilder builder,
            @Qualifier("warehouseDataSource") DataSource dataSource) {

        Map<String, Object> properties = new HashMap<>();
        properties.put("hibernate.hbm2ddl.auto", "update");
        properties.put("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect");

        return builder
                .dataSource(dataSource)
                .packages("com.fikrie.warehub.model.warehouse")
                .persistenceUnit("warehouse")
                .properties(properties)
                .build();
    }

    @Primary
    @Bean
    public PlatformTransactionManager warehouseTransactionManager(
            @Qualifier("warehouseEntityManagerFactory") EntityManagerFactory entityManagerFactory) {
        return new JpaTransactionManager(entityManagerFactory);
    }
}
