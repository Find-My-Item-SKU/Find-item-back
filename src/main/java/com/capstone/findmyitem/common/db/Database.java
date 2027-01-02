package com.capstone.findmyitem.common.db;

import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.stereotype.Component;

/** Identify the actual connection, even if a development profile overrides the URL. */
@Component
public final class Database {
    private final boolean mysql;

    public Database(DataSource dataSource) throws SQLException {
        try (var connection = dataSource.getConnection()) {
            mysql = switch (connection.getMetaData().getDatabaseProductName()) {
                case "MySQL" -> true;
                case "H2" -> false;
                default -> throw new IllegalStateException("Unsupported database");
            };
        }
    }

    public boolean mysql() { return mysql; }
}
