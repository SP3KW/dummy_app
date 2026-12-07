package pl.devopslab;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributeView;
import java.time.Instant;
import java.util.*;

final class LogFiles {
    static Path directory() throws IOException {
        Path dir = Database.path("APP_LOG_DIR").toAbsolutePath().normalize();
        if (dir.getParent()==null || !dir.equals(dir.toRealPath()) || !Files.isDirectory(dir))
            throw new IOException("Invalid log directory");
        return dir;
    }
    static String generate() throws IOException {
        String file = "devops-lab-" + UUID.randomUUID() + ".log";
        String[] events = {"INFO test record processed","WARN simulated query delay","ERROR simulated validation failure"};
        try (var w = Files.newBufferedWriter(directory().resolve(file), StandardOpenOption.CREATE_NEW)) {
            for (int i=0; i<30; i++) {
                w.write(Instant.now() + " TEST " + events[i % events.length]);
                w.newLine();
            }
        }
        return "Generated 30 test entries in " + file;
    }
    static String delete() throws IOException {
        int count = 0;
        Path dir = directory();
        try (var stream = Files.newDirectoryStream(dir)) {
            for (Path path : stream) {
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
