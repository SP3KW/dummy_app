package pl.devopslab;

import java.io.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.postgresql.ds.PGSimpleDataSource;

final class Database {
    static String setting(String name) {
        return System.getProperty(name, System.getenv(name));
    }
    static Path path(String name) throws IOException {
        String value = setting(name);
        if (value == null || value.isBlank()) throw new IOException("Missing " + name);
        return Path.of(value);
    }
    static Map<String,String> parse(Path path) throws IOException {
        Map<String,String> fields = new HashMap<>();
        for (String line : Files.readAllLines(path)) {
            line = line.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int split = line.indexOf(':');
            if (split < 1) throw new IOException("Invalid database configuration");
            fields.put(line.substring(0,split).strip(), line.substring(split+1).strip());
        }
        for (String key : List.of("Host","Port","Database","User","Password"))
            if (fields.getOrDefault(key,"").isBlank()) throw new IOException("Missing database field");
        return fields;
    }
    static Connection open() throws SQLException, IOException {
        var fields = parse(path("APP_DB_CONFIG"));
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setServerNames(new String[]{fields.get("Host")});
        int port = Integer.parseInt(fields.get("Port"));
        if (port < 1 || port > 65535) throw new IOException("Invalid database port");
        ds.setPortNumbers(new int[]{port});
        ds.setDatabaseName(fields.get("Database"));
        ds.setUser(fields.get("User"));
        ds.setPassword(fields.get("Password"));
        ds.setConnectTimeout(3);
        ds.setSocketTimeout(10);
        ds.setApplicationName("devops-lab");
        return ds.getConnection();
    }
    static long count(Connection db, String sql) throws SQLException {
        try (var s = db.createStatement(); var r = s.executeQuery(sql)) {
            r.next();
            return r.getLong(1);
        }
    }
    static int batchSize() {
        var size = setting("APP_BATCH_SIZE");
        int n = size == null ? 500 : Integer.parseInt(size);
        if (n < 1 || n > 10000) throw new IllegalArgumentException("Invalid APP_BATCH_SIZE");
        return n;
    }
    static int insert(Connection db, UUID batch, int size) throws SQLException {
        try (var s = db.prepareStatement("""
            INSERT INTO devops_lab.workload(batch_id,payload,expires_at)
            SELECT ?,md5(random()::text),statement_timestamp()+interval '60 seconds'
            FROM generate_series(1,?)
            """)) {
            s.setObject(1,batch);
            s.setInt(2,size);
            return s.executeUpdate();
        }
    }
    static Map<UUID,Integer> expire(Connection db) throws SQLException {
        var removed = new LinkedHashMap<UUID,Integer>();
        try (var s = db.createStatement(); var r = s.executeQuery("""
            WITH expired AS (SELECT batch_id FROM devops_lab.workload GROUP BY batch_id
                HAVING max(expires_at) <= statement_timestamp()),
            removed AS (DELETE FROM devops_lab.workload w USING expired e
                WHERE w.batch_id=e.batch_id RETURNING w.batch_id)
            SELECT batch_id,count(*) FROM removed GROUP BY batch_id
            """)) {
            while (r.next()) removed.put(r.getObject(1,UUID.class),r.getInt(2));
        }
        return removed;
    }
    static void reset(Connection db) throws SQLException {
        db.setAutoCommit(false);
        try (var s = db.createStatement()) {
            s.execute("LOCK TABLE ONLY devops_lab.workload IN ACCESS EXCLUSIVE MODE");
            try (var r = s.executeQuery("SELECT obj_description('devops_lab.workload'::regclass,'pg_class')")) {
                if (!r.next() || !"DEVOPS LAB exclusive scratch v1".equals(r.getString(1)))
                    throw new SQLException("Scratch table marker missing","55000");
            }
            s.execute("TRUNCATE ONLY devops_lab.workload RESTRICT");
            db.commit();
        } catch (SQLException ex) {
            db.rollback();
            throw ex;
        }
    }
}
