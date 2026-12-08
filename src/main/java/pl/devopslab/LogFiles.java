package pl.devopslab;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributeView;
import java.time.Instant;
import java.util.*;

final class LogFiles {
    private static final java.util.regex.Pattern GENERATED = java.util.regex.Pattern.compile(
        "devops-lab-[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\\.log");
    static Path directory() throws IOException {
        Path dir = Database.path("APP_LOG_DIR").toAbsolutePath().normalize();
        if (dir.getParent()==null || !dir.equals(dir.toRealPath()) || !Files.isDirectory(dir))
            throw new IOException("Invalid log directory");
        return dir;
    }
    static final long TARGET_BYTES = 200_000_000L;
    record Run(String file, long entries, long bytes) {}

    static Run generate(long target) throws IOException {
        Path dir = directory();
        if (Files.getFileStore(dir).getUsableSpace() < target + 1024)
            throw new Database.ConfigError("Insufficient free space in APP_LOG_DIR for this run");
        String run = UUID.randomUUID().toString();
        String file = "devops-lab-" + run + ".log";
        Path path = dir.resolve(file);
        long bytes = 0, entries = 0;
        String[] events = {"INFO test record processed","WARN simulated query delay","ERROR simulated validation failure"};
        try (var channel = java.nio.channels.FileChannel.open(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
             var out = new BufferedOutputStream(java.nio.channels.Channels.newOutputStream(channel), 131072)) {
            while (bytes < target) {
                String event = entries % 100 == 99 ? events[2] : entries % 10 == 9 ? events[1] : events[0];
                String line = Instant.now() + " TEST " + event + " run_id=" + run + " seq=" + (++entries) + "\n";
                byte[] encoded = line.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                out.write(encoded);
                bytes += encoded.length;
            }
            out.flush();
            channel.force(true);
        }
        return new Run(file, entries, bytes);
    }
    static String delete() throws IOException { return delete(false); }
    static String delete(boolean generatedOnly) throws IOException {
        int count = 0;
        Path dir = directory();
        try (var stream = Files.newDirectoryStream(dir)) {
            for (Path path : stream) {
                if (generatedOnly && !GENERATED.matcher(path.getFileName().toString()).matches()) continue;
                if (stream instanceof SecureDirectoryStream<Path> secure) {
                    var name = path.getFileName();
                    var attrs = secure.getFileAttributeView(name,BasicFileAttributeView.class,LinkOption.NOFOLLOW_LINKS);
                    if (!attrs.readAttributes().isRegularFile()) continue;
                    secure.deleteFile(name);
                } else {
                    if (!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)) continue;
                    Files.delete(path);
                }
                count++;
            }
        } catch (IOException ex) {
            throw new IOException("Deleted " + count + " files before a directory access error");
        }
        return "Deleted " + count + " log files";
    }
}
