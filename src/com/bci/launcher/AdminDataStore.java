package com.bci.launcher;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

/** Append-only, user-profile journal. Never pass credentials or invitation tokens. */
final class AdminDataStore {
    static final String HEADER = "Time (UTC)\tEvent\tClient ID\tMachine\tIP\tWindows user\tJob ID\tDirectory\tStatus\tDetails\n";
    record Event(long time, String type, String id, String name, String ip,
                 String user, String job, String directory, String status, String detail) {}
    private final Path folder;
    private final Path journal;
    private final List<Event> events = new ArrayList<>();
    private final Map<String, Event> seen = new LinkedHashMap<>();
    private final Map<String, Event> deployments = new LinkedHashMap<>();
    private String lastDirectory = "";
    private long lastApplied;
    private String auditError = "";

    static Path folder() {
        String app = System.getenv("LOCALAPPDATA");
        if (app == null || app.isBlank()) app = System.getProperty("user.home");
        return Path.of(app, "BCIPL", "Launcher", "admin-data");
    }

    AdminDataStore() throws IOException { this(folder()); }
    AdminDataStore(Path folder) throws IOException {
        this.folder = folder;
        journal = folder.resolve("admin-history.log");
        Files.createDirectories(folder);
        if (!Files.exists(journal)) {
            Files.writeString(journal, HEADER, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        }
        // A crash can leave an incomplete final record. Preserve the file for inspection
        // and discard only the incomplete trailing bytes before subsequent appends.
        try (RandomAccessFile file = new RandomAccessFile(journal.toFile(), "rw")) {
            long end = file.length();
            if (end > 0) {
                file.seek(end - 1);
                if (file.read() != '\n') {
                    long pos = end - 1;
                    while (pos >= 0) {
                        file.seek(pos);
                        if (file.read() == '\n') break;
                        pos--;
                    }
                    if (pos < 0) throw new IOException("Admin log header is incomplete.");
                    Files.copy(journal, folder.resolve("admin-history-recovery-" + UUID.randomUUID() + ".log"));
                    file.setLength(pos + 1);
                }
            }
        }
        try (BufferedReader reader = Files.newBufferedReader(journal, StandardCharsets.UTF_8)) {
            if (!HEADER.stripTrailing().equals(reader.readLine()))
                throw new IOException("Unexpected admin log format: " + journal);
            String line;
            while ((line = reader.readLine()) != null) {
                String[] p = line.split("\t", -1);
                if (p.length != 10) throw new IOException("Invalid admin log record; inspect " + journal);
                try {
                    index(new Event(Instant.parse(p[0]).toEpochMilli(), p[1], p[2], p[3],
                            p[4], p[5], p[6], p[7], p[8], p[9]));
                } catch (RuntimeException ex) {
                    throw new IOException("Invalid admin log timestamp or record.", ex);
                }
            }
        }
    }

    private static String clean(String value) {
        if (value == null) return "";
        // Keep UNC backslashes readable. Prevent multiline/log injection.
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < value.length() && result.length() < 4096; i++) {
            char c = value.charAt(i);
            result.append(Character.isISOControl(c) || c == '\u2028' || c == '\u2029' ? ' ' : c);
        }
        return result.toString();
    }

    synchronized Event add(String type, String id, String name, String ip,
                           String user, String job, String directory, String status, String detail)
            throws IOException {
        Event e = new Event(System.currentTimeMillis(), clean(type), clean(id),
                clean(name), clean(ip), clean(user), clean(job), clean(directory), clean(status), clean(detail));
        String line = String.join("\t", Instant.ofEpochMilli(e.time()).toString(), e.type(), e.id(),
                e.name(), e.ip(), e.user(), e.job(), e.directory(), e.status(), e.detail()) + "\n";
        byte[] bytes = line.getBytes(StandardCharsets.UTF_8);
        try (FileChannel out = FileChannel.open(journal, StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
            long start = out.size();
            try {
                ByteBuffer data = ByteBuffer.wrap(bytes);
                while (data.hasRemaining()) out.write(data);
                out.force(false);
            } catch (IOException ex) {
                try { out.truncate(start); } catch (IOException rollback) { ex.addSuppressed(rollback); }
                throw ex;
            }
        } catch (IOException ex) {
            auditError = "Admin log write failed; check storage permissions and available disk space";
            throw ex;
        }
        index(e);
        return e;
    }

    private void index(Event e) {
        if ("CLIENT".equals(e.type())) {
            seen.put(e.id(), e);
        } else {
            events.add(e);
            if ("DEPLOYMENT".equals(e.type())) deployments.put(e.id(), e);
            if ("ADMIN_CONFIG".equals(e.type()) && "Configured".equals(e.status())) {
                lastDirectory = e.directory();
                lastApplied = e.time();
            }
        }
    }

    synchronized Map<String, Event> machines() { return new LinkedHashMap<>(seen); }
    synchronized Map<String, Event> latestDeployments() { return new LinkedHashMap<>(deployments); }
    synchronized List<Event> history() { return List.copyOf(events); }
    synchronized String lastDirectory() { return lastDirectory; }
    synchronized long lastApplied() { return lastApplied; }
    synchronized String auditError() { return auditError; }
}
