package com.spire.copilot.config;

import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Two explicitly isolated datasources: business (MySQL, used by MyBatis-Plus)
 * and vector (PostgreSQL/pgvector, used only through vectorJdbcTemplate).
 * @Primary is deliberate here: DataSourceRoutingTest proves each datasource
 * reaches the correct database engine via SELECT VERSION().
 */
@Configuration
@EnableConfigurationProperties({BusinessDataSourceProperties.class, VectorDataSourceProperties.class})
public class DataSourceConfiguration {

    @Bean
    @Primary
    public DataSource businessDataSource(BusinessDataSourceProperties properties) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setPoolName("business-pool");
        dataSource.setDriverClassName(properties.getDriverClassName());
        dataSource.setJdbcUrl(properties.getUrl());
        dataSource.setUsername(properties.getUsername());
        dataSource.setPassword(properties.getPassword());
        dataSource.setMaximumPoolSize(5);
        dataSource.setConnectionTimeout(5_000);
        return dataSource;
    }

    @Bean
    public DataSource vectorDataSource(VectorDataSourceProperties properties) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setPoolName("vector-pool");
        dataSource.setDriverClassName(properties.getDriverClassName());
        dataSource.setJdbcUrl(properties.getUrl());
        dataSource.setUsername(properties.getUsername());
        dataSource.setPassword(properties.getPassword());
        dataSource.setMaximumPoolSize(5);
        dataSource.setConnectionTimeout(5_000);
        return dataSource;
    }

    @Bean("vectorJdbcTemplate")
    public JdbcTemplate vectorJdbcTemplate(@Qualifier("vectorDataSource") DataSource vectorDataSource) {
        return new JdbcTemplate(vectorDataSource);
    }
}
