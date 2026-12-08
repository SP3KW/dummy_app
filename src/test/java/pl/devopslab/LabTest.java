package pl.devopslab;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;

class LabTest {
    @TempDir Path temp;
    @AfterEach void clear() { System.clearProperty("APP_LOG_DIR"); }
    @Test void configPreservesDelimitersAndSkipsComments() throws Exception {
        Path config = temp.resolve("example");
        Files.writeString(config,"\uFEFF #Postgres\nhOsT: db.example.invalid\nPort: 5433\nDatabase: lab\nUser: lab\nPassword: a:b #c\n");
        var fields = Database.parse(config);
        assertEquals("db.example.invalid",fields.get("Host"));
        assertEquals("a:b #c",fields.get("Password"));
    }
    @Test void incompleteConfigFails() throws Exception {
        Path config = Files.writeString(temp.resolve("example"),"Host: db\n");
        assertEquals("Missing field Port in APP_DB_CONFIG",
            assertThrows(Database.ConfigError.class,()->Database.parse(config)).getMessage());
        assertEquals("APP_DB_CONFIG points to a missing file",
            assertThrows(Database.ConfigError.class,()->Database.parse(temp.resolve("missing"))).getMessage());
    }
    @Test void logsStayWithinDirectory() throws Exception {
        System.setProperty("APP_LOG_DIR",temp.toString());
        var run = LogFiles.generate(32768);
        assertTrue(run.bytes() >= 8192);
        try (var files = Files.list(temp)) {
            var lines = Files.readAllLines(files.findFirst().orElseThrow());
            assertEquals(run.entries(),lines.size());
            for (var level : List.of("INFO","WARN","ERROR")) assertTrue(lines.stream().anyMatch(l->l.contains(" TEST "+level)));
        }
        Path nested = Files.writeString(Files.createDirectory(temp.resolve("nested")).resolve("keep"),"keep");
        Files.createFile(temp.resolve("other.log"));
        assertEquals("Deleted 1 log files",LogFiles.delete(true));
        assertTrue(Files.exists(temp.resolve("other.log")));
        assertEquals("Deleted 1 log files",LogFiles.delete());
        assertTrue(Files.exists(nested));
    }
    @Test void symlinkIsPreserved() throws Exception {
        System.setProperty("APP_LOG_DIR",temp.toString());
        Path nested = Files.createDirectory(temp.resolve("nested"));
        Path keep = Files.createFile(nested.resolve("keep"));
        try { Files.createSymbolicLink(temp.resolve("link"),keep); }
        catch (FileSystemException | UnsupportedOperationException ex) { Assumptions.abort("Symlink creation unavailable"); }
        assertEquals("Deleted 0 log files",LogFiles.delete());
        assertTrue(Files.exists(keep));
        assertTrue(Files.isSymbolicLink(temp.resolve("link")));
    }
    @Test void onlyExpiredBatchIsRemoved() throws Exception {
        Assumptions.assumeTrue("true".equals(System.getenv("LAB_ISOLATED_DB_TEST")));
        try (var db = Database.open()) {
            db.setAutoCommit(false);
            try {
                var old = UUID.randomUUID(); var live = UUID.randomUUID();
                Database.insert(db,old,3); Database.insert(db,live,7);
                try (var s = db.prepareStatement("UPDATE public.workload SET expires_at=now()-interval '1 minute' WHERE batch_id=?")) {
                    s.setObject(1,old); s.executeUpdate();
                }
                assertEquals(Map.of(old,3),Database.expire(db));
                try (var s = db.prepareStatement("SELECT count(*) FROM public.workload WHERE batch_id=?")) {
                    s.setObject(1,live);
                    try (var r = s.executeQuery()) { assertTrue(r.next()); assertEquals(7,r.getInt(1)); }
                }
            } finally { db.rollback(); }
        }
    }
}
