package com.spire.copilot.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Proves the dual-datasource wiring: business must reach MySQL, vector must
 * reach PostgreSQL, and vectorJdbcTemplate must use the vector datasource.
 * Skipped (not failed) when a database is unreachable, so laptops without
 * Docker can still run the rest of the suite.
 */
@SpringBootTest
@ActiveProfiles("local")
class DataSourceRoutingTest {

    @Autowired
    @Qualifier("businessDataSource")
    private DataSource businessDataSource;

    @Autowired
    @Qualifier("vectorDataSource")
    private DataSource vectorDataSource;

    @Autowired
    @Qualifier("vectorJdbcTemplate")
    private JdbcTemplate vectorJdbcTemplate;

    @Autowired
    private BusinessDataSourceProperties businessProperties;

    @Autowired
    private VectorDataSourceProperties vectorProperties;

    private static String versionOf(DataSource dataSource) throws Exception {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT VERSION()")) {
            assertThat(rs.next()).isTrue();
            return rs.getString(1);
        }
    }

    private boolean reachable(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection()) {
            return connection.isValid(3);
        } catch (Exception e) {
            return false;
        }
    }

    @Test
    void businessDataSourceReachesMysql() throws Exception {
        assumeTrue(reachable(businessDataSource), "MySQL not reachable at " + businessProperties.getUrl());
        try (Connection connection = businessDataSource.getConnection()) {
            // MySQL VERSION() is numeric ("8.0.x"); identify engine via JDBC metadata.
            assertThat(connection.getMetaData().getDatabaseProductName()).containsIgnoringCase("mysql");
        }
    }

    @Test
    void vectorDataSourceReachesPostgres() throws Exception {
        assumeTrue(reachable(vectorDataSource), "PostgreSQL not reachable at " + vectorProperties.getUrl());
        assertThat(versionOf(vectorDataSource)).startsWith("PostgreSQL");
    }

    @Test
    void vectorJdbcTemplateUsesVectorDataSource() throws Exception {
        assumeTrue(reachable(vectorDataSource), "PostgreSQL not reachable at " + vectorProperties.getUrl());
        String viaTemplate = vectorJdbcTemplate.queryForObject("SELECT VERSION()", String.class);
        assertThat(viaTemplate).isEqualTo(versionOf(vectorDataSource));
    }

    @Test
    void rawUrlsPointToDifferentEngines() throws Exception {
        // Engine check independent of Spring wiring: driver-level VERSION() via plain JDBC.
        assumeTrue(reachable(businessDataSource) && reachable(vectorDataSource),
                "both databases must be reachable for cross-engine proof");
        try (Connection mysql = DriverManager.getConnection(businessProperties.getUrl(),
                businessProperties.getUsername(), businessProperties.getPassword());
                Connection pg = DriverManager.getConnection(vectorProperties.getUrl(),
                        vectorProperties.getUsername(), vectorProperties.getPassword())) {
            assertThat(mysql.getMetaData().getDatabaseProductName()).containsIgnoringCase("mysql");
            assertThat(pg.getMetaData().getDatabaseProductName()).containsIgnoringCase("postgresql");
        }
    }
}
