package com.capstone.findmyitem.common.db;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;

@Component
public class Inserts {
    private final JdbcTemplate db;

    public Inserts(JdbcTemplate db) {
        this.db = db;
    }

    public long insert(String sql, Object... args) {
        var keys = new GeneratedKeyHolder();
        db.update(connection -> {
            var statement = connection.prepareStatement(sql, new String[]{"id"});
            for (int i = 0; i < args.length; i++) statement.setObject(i + 1, args[i]);
            return statement;
        }, keys);
        var id = keys.getKey();
        if (id == null) throw new IllegalStateException("Missing generated key");
        return id.longValue();
    }
}
