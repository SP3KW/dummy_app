package pl.devopslab;

import jakarta.annotation.Resource;
import jakarta.enterprise.concurrent.ManagedScheduledExecutorService;
import jakarta.json.*;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

@WebServlet(urlPatterns={"/api/*","/health","/metrics"},loadOnStartup=1)
public class Console extends HttpServlet {
    @Resource(lookup="java:comp/DefaultManagedScheduledExecutorService")
    private ManagedScheduledExecutorService scheduler;
    private ScheduledFuture<?> timer;
    private boolean initialized;
    private final Deque<String> events = new ArrayDeque<>();
    private String last = "Waiting for action", maintenanceError = "", databaseState = "";
    private String release, warRelease;
    private String alertResult = "", workloadResult = "";
    private record Card(String operation, String message) {}
    private final Map<String,Card> latestCards = new HashMap<>();

    private static String category(String op) {
        return switch (op) {
            case "/logs", "/delete" -> "logs";
            case "/generate-alerts", "/alerts", "/delete-alerts" -> "alerts";
            case "/workload", "/analyze-workload", "/delete-workload" -> "workload";
            default -> throw new IllegalArgumentException("Unknown operation");
        };
    }

    private UUID latestBatch;
    private int latestInserted;
    private final AtomicLong logRuns = new AtomicLong(), workloadRuns = new AtomicLong(), errors = new AtomicLong();

    private long logBytes, alertRows, workloadRows, alertsCleared, workloadCleared;
    private double lastLogSeconds;

    @Override public void init() {
        try (var in = Console.class.getResourceAsStream("/release.txt")) {
            warRelease = new String(Objects.requireNonNull(in).readAllBytes(),StandardCharsets.UTF_8).strip();
        } catch (IOException e) { throw new IllegalStateException("Cannot read embedded release"); }
        release = warRelease;
        note("Ready");
        try {
            String external = Files.readString(Database.path("APP_RELEASE_FILE")).strip();
            if (!external.matches("[0-9]{1,6}(\\.[0-9]{1,6}){2}")) throw new IOException();
            release = external;
            if (!release.equals(warRelease)) note("Release mismatch: server " + release + ", WAR " + warRelease);
        } catch (Exception ex) { note("Using embedded WAR release " + warRelease); }
        try {
            note("Startup log cleanup: " + LogFiles.delete(true));
        } catch (Exception ex) {
            errors.incrementAndGet();
            note("Startup log cleanup failed: check APP_LOG_DIR and permissions");
        }
        timer = scheduler.scheduleWithFixedDelay(this::maintain,0,3,TimeUnit.SECONDS);
    }
    @Override public void destroy() { if (timer != null) timer.cancel(false); }
    private synchronized void note(String message) {
        events.addFirst(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS) + "  " + message);
        if (events.size() > 25) events.removeLast();
    }
    private synchronized void action(String message) { last = message; note(message); }
    private synchronized void maintain() {
        try (var db = Database.open()) {
            if (!initialized) {
                Database.reset(db);
                initialized = true;
                note("Alerts and workload cleared at startup");
            }
            Database.expire(db).forEach((batch,count) -> {
                workloadCleared += count;
                if (batch.equals(latestBatch)) {
                    workloadResult = "Inserted: " + latestInserted + " · Deleted: " + count + " · Cleanup complete";
                    var card = latestCards.get("workload");
                    if (card != null && card.operation().equals("workload"))
                        latestCards.put("workload", new Card("workload", workloadResult));
                }
                action("Deleted " + count + " rows from batch " + batch);
            });
            if (!maintenanceError.isEmpty()) note("Workload maintenance recovered");
            maintenanceError = "";
        } catch (Exception ex) {
            String message = problem(ex);
            if (!message.equals(maintenanceError)) { errors.incrementAndGet(); note("Workload maintenance: " + message); }
            maintenanceError = message;
        }
    }
    private void requireInitialized() {
        if (!initialized) maintain();
        if (!initialized) throw new IllegalStateException();
    }
    private static String problem(Exception ex) {
        if (ex instanceof Database.ConfigError) return ex.getMessage();
        if (ex instanceof SQLException sql) {
            String state = Objects.toString(sql.getSQLState(),"");
            if (state.equals("42P01") || state.equals("3F000")) return "Required table or schema is missing";
            if (state.startsWith("28")) return "PostgreSQL rejected login: check credentials and pg_hba.conf";
            if (state.startsWith("08")) return "Cannot connect to PostgreSQL: check Host, Port and server availability";
            if (state.equals("3D000")) return "Configured database does not exist";
            if (state.equals("42501")) return "Database permission denied";
            if (state.equals("55000")) return "Workload table ownership marker missing";
            return "Database operation failed (SQLSTATE " + state + ")";
        }
        return "Check APP_DB_CONFIG, its format and file permissions";
    }
    private synchronized String probe() {
        String status;
        try (var db = Database.open()) {
            Database.count(db,"SELECT 1");
            status = "Connected";
        } catch (Exception ex) { status = problem(ex); }
        if (!status.equals(databaseState)) {
            note("PostgreSQL: " + status);
            if (!status.equals("Connected")) errors.incrementAndGet();
            databaseState = status;
        }
        return status;
    }
    private static void json(HttpServletResponse res, JsonObjectBuilder body) throws IOException {
        res.setContentType("application/json;charset=UTF-8");
        res.getWriter().print(body.build());
    }
    @Override protected synchronized void doGet(HttpServletRequest req,HttpServletResponse res) throws IOException {
        res.setHeader("Cache-Control","no-store");
        if (req.getServletPath().equals("/metrics")) {
            res.setContentType("text/plain; version=0.0.4; charset=UTF-8");
            var out = res.getWriter();
            out.println("devopslab_log_runs_total " + logRuns.get());
            out.println("devopslab_workload_runs_total " + workloadRuns.get());
            out.println("devopslab_log_bytes_written_total " + logBytes);
            out.println("devopslab_last_log_write_seconds " + lastLogSeconds);
            out.println("devopslab_alert_rows_inserted_total " + alertRows);
            out.println("devopslab_workload_rows_inserted_total " + workloadRows);
            out.println("devopslab_alert_rows_cleared_total " + alertsCleared);
            out.println("devopslab_workload_rows_cleared_total " + workloadCleared);
            out.println("devopslab_errors_total " + errors.get());
            try (var db = Database.open()) {
                out.println("devopslab_active_workloads " + Database.count(db,"SELECT count(DISTINCT batch_id) FROM public.workload"));
            } catch (Exception ex) { out.println("devopslab_active_workloads NaN"); }
            return;
        }
        if (!req.getServletPath().equals("/health") && !"/status".equals(req.getPathInfo())) { res.sendError(404); return; }
        String db = probe();
        var body = Json.createObjectBuilder().add("application","Running").add("database",db);
        if (req.getServletPath().equals("/health")) {
            if (!db.equals("Connected")) res.setStatus(503);
        } else {
            var history = Json.createArrayBuilder();
            events.forEach(history::add);
            var cards = Json.createObjectBuilder();
            latestCards.values().forEach(card -> cards.add(card.operation(),card.message()));
            body.add("cards",cards);
            body.add("alertResult",alertResult).add("workloadResult",workloadResult).add("maintenanceError",maintenanceError);
            body.add("last",last).add("activity",history).add("release",release).add("warRelease",warRelease);
        }
        json(res,body);
    }
    @Override protected synchronized void doPost(HttpServletRequest req,HttpServletResponse res) throws IOException {
        res.setHeader("Cache-Control","no-store");
        if (!"/api".equals(req.getServletPath()) || req.getPathInfo()==null) { res.sendError(404); return; }
        if (!"1".equals(req.getHeader("X-Lab-Action"))) { res.sendError(403); return; }
        String op = req.getPathInfo();
        String result;
        var body = Json.createObjectBuilder();
        Long after = null;
        if (req.getParameter("after") != null) {
            try { after = Long.valueOf(req.getParameter("after")); }
            catch (NumberFormatException ex) { res.setStatus(400); json(res, body.add("message","Invalid record cursor")); return; }
        }
        try {
            switch (op) {
                case "/logs" -> {
                    long start = System.nanoTime();
                    var run = LogFiles.generate(LogFiles.TARGET_BYTES);
                    lastLogSeconds = (System.nanoTime() - start) / 1e9;
                    logBytes += run.bytes();
                    logRuns.incrementAndGet();
                    result = "Generated " + run.bytes() + " bytes · " + run.entries() + " entries · " + run.file();
                }
                case "/delete-alerts", "/delete-workload" -> {
                    requireInitialized();
                    boolean alerts = op.equals("/delete-alerts");
                    try (var db = Database.open()) {
                        long n = (alerts ? RecordBrowser.ALERTS : RecordBrowser.WORKLOAD).clear(db);
                        result = "Deleted " + n + (alerts ? " alerts" : " workload records");
                        if (alerts) {
                            alertsCleared += n;
                            alertResult = "Found 0 alerts";
                        } else {
                            workloadCleared += n;
                            latestBatch = null;
                            workloadResult = result;
                        }
                    }
                }
                case "/delete" -> result = LogFiles.delete();
                case "/alerts", "/analyze-workload" -> {
                    requireInitialized();
                    boolean alerts = op.equals("/alerts");
                    var browser = alerts ? RecordBrowser.ALERTS : RecordBrowser.WORKLOAD;
                    try (var db = Database.open()) {
                        long total = browser.page(db, after, body);
                        result = "Found " + total + (alerts ? " alerts" : " workload records");
                    }
                }
                case "/generate-alerts" -> {
                    requireInitialized();
                    try (var db = Database.open(); var s = db.createStatement()) {
                        int n = s.executeUpdate("""
                            INSERT INTO public.alerts(message)
                            SELECT 'DEVOPS LAB test alert ' || i || ' / ' || gen_random_uuid()
                            FROM generate_series(1,50000) AS i
                            """);
                        alertRows += n;
                        result = "Inserted " + n + " alerts";
                    }
                }
                case "/workload" -> {
                    requireInitialized();
                    UUID batch = UUID.randomUUID();
                    try (var db = Database.open()) {
                        int n = Database.insert(db,batch,Database.batchSize());
                        workloadRuns.incrementAndGet();
                        workloadRows += n;
                        latestBatch = batch;
                        latestInserted = n;
                        workloadResult = "Inserted: " + n + " · Deleted: 0 · Cleanup pending";
                        result = "Started batch " + batch + " · " + n + " rows · cleanup in about 60 seconds";
                    }
                }
                default -> { res.sendError(404); return; }
            }
        } catch (Exception ex) {
            errors.incrementAndGet();
            res.setStatus(503);
            if (op.equals("/logs") || op.equals("/delete"))
                result = ex instanceof Database.ConfigError || (ex.getMessage()!=null && ex.getMessage().startsWith("Deleted "))
                    ? ex.getMessage() : "WildFly needs a writable, accessible directory at APP_LOG_DIR";
            else if (ex instanceof IllegalStateException) result = "Database initialization: " + maintenanceError;
            else if (op.equals("/workload") && ex instanceof IllegalArgumentException) result = "Check APP_BATCH_SIZE and database configuration";
            else result = problem(ex);
        }
        if (op.equals("/alerts")) alertResult = result;
        if (op.equals("/workload") && res.getStatus() >= 400) {
            workloadResult = result;
            latestBatch = null;
        }
        String message = op.equals("/workload") && res.getStatus() < 400 ? workloadResult : result;
        latestCards.put(category(op), new Card(op.substring(1), message));
        action(result);
        json(res,body.add("message",result));
    }
}
