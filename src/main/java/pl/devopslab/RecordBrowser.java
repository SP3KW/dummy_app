package pl.devopslab;

import jakarta.json.*;
import java.sql.*;

enum RecordBrowser {
    ALERTS("public.alerts", "id, message"),
    WORKLOAD("public.workload", "id, batch_id, payload, expires_at");

    private final String table;
    private final String columns;
    private static final int PAGE_SIZE = 20;

    RecordBrowser(String table, String columns) {
        this.table = table;
        this.columns = columns;
    }

    long clear(Connection db) throws SQLException {
        db.setAutoCommit(false);
        try (var stmt = db.createStatement()) {
            stmt.execute("LOCK TABLE ONLY " + table + " IN ACCESS EXCLUSIVE MODE");
            long count = Database.count(db, "SELECT count(*) FROM ONLY " + table);
            stmt.execute("TRUNCATE ONLY " + table + " RESTRICT");
            db.commit();
            return count;
        } catch (SQLException ex) {
            db.rollback();
            throw ex;
        }
    }

    long page(Connection db, Long after, JsonObjectBuilder response) throws SQLException {
        db.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        db.setAutoCommit(false);
        try {
            long total = Database.count(db, "SELECT count(*) FROM " + table);
            String filter = after == null ? "" : " WHERE id > ?";
            String sql = "SELECT " + columns + " FROM " + table + filter + " ORDER BY id LIMIT 21";
            var rows = Json.createArrayBuilder();
            String cursor = null;
            boolean more = false;
            try (var query = db.prepareStatement(sql)) {
                if (after != null) query.setLong(1, after);
                try (var result = query.executeQuery()) {
                    int shown = 0;
                    while (result.next()) {
                        if (shown == PAGE_SIZE) { more = true; break; }
                        var row = Json.createObjectBuilder();
                        var meta = result.getMetaData();
                        for (int i = 1; i <= meta.getColumnCount(); i++) {
                            String value = result.getString(i);
                            String label = meta.getColumnLabel(i);
                            if (value == null) row.addNull(label);
                            else row.add(label, value);
                        }
                        rows.add(row);
                        cursor = result.getString("id");
                        shown++;
                    }
                }
            }
            db.commit();
            response.add("rows", rows).add("total", total);
            if (more) response.add("next", cursor);
            else response.addNull("next");
            return total;
        } catch (SQLException ex) {
            db.rollback();
            throw ex;
        }
    }
}
