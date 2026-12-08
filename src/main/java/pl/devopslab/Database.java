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
    // Only messages created here are suitable for display. Driver and parser
    // exceptions may contain values from the credentials file.
    static final class ConfigError extends IOException {
        ConfigError(String message) { super(message); }
    }

    static Path path(String name) throws IOException {
        String value = setting(name);
        if (value == null || value.isBlank())
            throw new ConfigError("Set " + name + " in the WildFly service environment");
        try {
            return Path.of(value);
        } catch (InvalidPathException ex) {
            throw new ConfigError("Invalid path in " + name);
        }
    }

    static Map<String,String> parse(Path path) throws IOException {
        List<String> lines;
        try {
            lines = Files.readAllLines(path);
        } catch (NoSuchFileException ex) {
            throw new ConfigError("APP_DB_CONFIG points to a missing file");
        } catch (AccessDeniedException ex) {
            throw new ConfigError("WildFly needs read access to APP_DB_CONFIG and traversal of its parent directories");
        } catch (java.nio.charset.CharacterCodingException ex) {
            throw new ConfigError("Save APP_DB_CONFIG as UTF-8");
        } catch (IOException ex) {
            throw new ConfigError("Cannot read APP_DB_CONFIG as a regular file");
        }
        Map<String,String> fields = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        int number = 0;
        for (String line : lines) {
            number++;
            if (number == 1 && line.startsWith("\uFEFF")) line = line.substring(1);
            line = line.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int split = line.indexOf(':');
            if (split < 1) throw new ConfigError("Expected Key: value at line " + number + " of APP_DB_CONFIG");
            fields.put(line.substring(0,split).strip(), line.substring(split+1).strip());
        }
        for (String key : List.of("Host","Port","Database","User","Password"))
            if (fields.getOrDefault(key,"").isBlank()) throw new ConfigError("Missing field " + key + " in APP_DB_CONFIG");
        return fields;
    }

    static Connection open() throws SQLException, IOException {
        var fields = parse(path("APP_DB_CONFIG"));
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setServerNames(new String[]{fields.get("Host")});
        int port;
        try { port = Integer.parseInt(fields.get("Port")); }
        catch (NumberFormatException ex) { throw new ConfigError("Port must be a number from 1 to 65535"); }
        if (port < 1 || port > 65535) throw new ConfigError("Port must be a number from 1 to 65535");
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
        int n = size == null ? 50_000 : Integer.parseInt(size);
        if (n < 1 || n > 50_000) throw new IllegalArgumentException("Invalid APP_BATCH_SIZE");
        return n;
    }
    static int insert(Connection db, UUID batch, int size) throws SQLException {
        try (var s = db.prepareStatement("""
            INSERT INTO public.workload(batch_id,payload,expires_at)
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
            WITH expired AS (SELECT batch_id FROM public.workload GROUP BY batch_id
                HAVING max(expires_at) <= statement_timestamp()),
            removed AS (DELETE FROM public.workload w USING expired e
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
            s.execute("LOCK TABLE ONLY public.workload IN ACCESS EXCLUSIVE MODE");
            try (var r = s.executeQuery("SELECT obj_description('public.workload'::regclass,'pg_class')")) {
                if (!r.next() || !"DEVOPS LAB exclusive scratch v1".equals(r.getString(1)))
                    throw new SQLException("Scratch table marker missing","55000");
            }
            // An incomplete schema upgrade must leave both tables intact.
            s.executeQuery("SELECT id, message FROM public.alerts LIMIT 0").close();
            s.executeQuery("SELECT id FROM public.workload LIMIT 0").close();
            s.execute("TRUNCATE ONLY public.alerts, ONLY public.workload RESTRICT");
            db.commit();
            db.setAutoCommit(true);
        } catch (SQLException ex) {
            db.rollback();
            throw ex;
        }
    }
}
