package io.github.luckyguys2.blockdead.loader;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** 오류를 모아 같은 것끼리 묶고 파일로 남긴다. 서버 API 에 의존하지 않는다. */
final class ErrorStore {

    private static final int EVENT_LIMIT = 50;
    private static final int TRACE_LIMIT = 80;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Pattern IPV4 = Pattern.compile("(?<![\\d.])(?:\\d{1,3}\\.){3}\\d{1,3}(?![\\d.])");
    private static final Pattern TOKEN = Pattern.compile("(?:gh[pousr]_|github_pat_)[A-Za-z0-9_]{20,}");

    static final class Entry {
        final int id;
        final String signature;
        String summary;
        int count;
        String body;

        Entry(int id, String signature, String summary, int count, String body) {
            this.id = id;
            this.signature = signature;
            this.summary = summary;
            this.count = count;
            this.body = body;
        }

        /** Claude 에게 붙여넣을 보고서. */
        String report() {
            return "[BD 오류 #" + id + "] " + count + "회 발생\n" + body;
        }
    }

    record Recorded(Entry entry, boolean first) {}

    private final Path directory;
    private final Consumer<String> warn;
    private final Deque<String> events = new ArrayDeque<>();
    private final Map<String, Entry> bySignature = new LinkedHashMap<>();
    private int nextId = 1;

    ErrorStore(Path directory, Consumer<String> warn) {
        this.directory = directory;
        this.warn = warn;
        load();
    }

    synchronized void event(String line) {
        events.addLast(LocalDateTime.now().format(TIME) + " " + sanitize(line));
        while (events.size() > EVENT_LIMIT) {
            events.removeFirst();
        }
    }

    synchronized Recorded record(String where, Throwable error, String environment) {
        String signature = signature(where, error);
        Entry entry = bySignature.get(signature);
        if (entry != null) {
            entry.count++;
            // 매 틱 터지는 오류가 디스크를 두드리지 않도록 가끔만 저장한다.
            if (entry.count <= 5 || entry.count % 100 == 0) {
                save(entry);
            }
            return new Recorded(entry, false);
        }
        String summary = sanitize(summary(error));
        StringBuilder body = new StringBuilder();
        body.append(environment).append('\n');
        body.append("처음 발생: ").append(LocalDateTime.now().format(TIME)).append('\n');
        body.append("위치: ").append(sanitize(where)).append('\n');
        body.append("예외: ").append(summary).append("\n\n");
        body.append(sanitize(trace(error))).append('\n');
        body.append("직전 기록:\n");
        if (events.isEmpty()) {
            body.append("(없음)\n");
        }
        events.forEach(line -> body.append(line).append('\n'));
        entry = new Entry(nextId++, signature, summary, 1, body.toString());
        bySignature.put(signature, entry);
        save(entry);
        return new Recorded(entry, true);
    }

    synchronized List<Entry> list() {
        List<Entry> list = new ArrayList<>(bySignature.values());
        list.sort(Comparator.comparingInt((Entry e) -> e.id).reversed());
        return list;
    }

    synchronized Optional<Entry> get(int id) {
        return bySignature.values().stream().filter(e -> e.id == id).findFirst();
    }

    /** 최근 오류 몇 개를 파일 하나로 묶는다. */
    synchronized Path writeReport(int limit) throws IOException {
        StringBuilder out = new StringBuilder();
        list().stream().limit(limit).forEach(e -> out.append(e.report()).append("\n----------\n"));
        if (out.isEmpty()) {
            out.append("기록된 오류가 없습니다.\n");
        }
        Files.createDirectories(directory);
        Path file = directory.resolve("report.txt");
        Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
        return file;
    }

    synchronized int clear() {
        int size = bySignature.size();
        for (Entry entry : bySignature.values()) {
            try {
                Files.deleteIfExists(file(entry.id));
            } catch (IOException e) {
                warn.accept("오류 파일을 지우지 못했습니다: " + e);
            }
        }
        bySignature.clear();
        return size;
    }

    synchronized void flush() {
        bySignature.values().forEach(this::save);
    }

    static String sanitize(String text) {
        String masked = IPV4.matcher(text).replaceAll("[IP]");
        return TOKEN.matcher(masked).replaceAll("[TOKEN]");
    }

    private static String summary(Throwable error) {
        Throwable root = root(error);
        String message = root.getMessage();
        String name = root.getClass().getSimpleName();
        String text = message == null ? name : name + ": " + message;
        text = text.replace('\n', ' ').replace('\r', ' ');
        return text.length() > 200 ? text.substring(0, 200) + "..." : text;
    }

    private static Throwable root(Throwable error) {
        Throwable current = error;
        for (int depth = 0; current.getCause() != null && depth < 20; depth++) {
            current = current.getCause();
        }
        return current;
    }

    private static String trace(Throwable error) {
        StringWriter writer = new StringWriter();
        error.printStackTrace(new PrintWriter(writer));
        List<String> lines = writer.toString().lines().toList();
        if (lines.size() <= TRACE_LIMIT) {
            return writer.toString();
        }
        // 원인(Caused by)은 보통 아래쪽에 있으므로 앞과 뒤를 모두 남긴다.
        List<String> kept = new ArrayList<>(lines.subList(0, TRACE_LIMIT / 2));
        kept.add("... (" + (lines.size() - TRACE_LIMIT) + "줄 생략) ...");
        kept.addAll(lines.subList(lines.size() - TRACE_LIMIT / 2, lines.size()));
        return String.join("\n", kept) + "\n";
    }

    private static String signature(String where, Throwable error) {
        Throwable root = root(error);
        StringBuilder key = new StringBuilder(where).append('|').append(root.getClass().getName());
        StackTraceElement[] stack = root.getStackTrace();
        for (int i = 0; i < Math.min(5, stack.length); i++) {
            key.append('|').append(stack[i].getClassName()).append('.')
                    .append(stack[i].getMethodName()).append(':').append(stack[i].getLineNumber());
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(key.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private Path file(int id) {
        return directory.resolve("error-" + id + ".txt");
    }

    private void save(Entry entry) {
        String text = "id=" + entry.id + "\ncount=" + entry.count + "\nsignature=" + entry.signature
                + "\nsummary=" + entry.summary + "\n---\n" + entry.body;
        try {
            Files.createDirectories(directory);
            Files.writeString(file(entry.id), text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            warn.accept("오류 파일을 저장하지 못했습니다: " + e);
        }
    }

    private void load() {
        if (!Files.isDirectory(directory)) {
            return;
        }
        List<Entry> loaded = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "error-*.txt")) {
            for (Path file : files) {
                try {
                    String text = Files.readString(file, StandardCharsets.UTF_8);
                    int split = text.indexOf("\n---\n");
                    String[] head = text.substring(0, split).split("\n", 4);
                    loaded.add(new Entry(
                            Integer.parseInt(head[0].substring("id=".length())),
                            head[2].substring("signature=".length()),
                            head[3].substring("summary=".length()),
                            Integer.parseInt(head[1].substring("count=".length())),
                            text.substring(split + "\n---\n".length())));
                } catch (IOException | RuntimeException e) {
                    warn.accept("오류 파일을 읽지 못했습니다: " + file.getFileName());
                }
            }
        } catch (IOException e) {
            warn.accept("오류 폴더를 읽지 못했습니다: " + e);
        }
        loaded.sort(Comparator.comparingInt(e -> e.id));
        for (Entry entry : loaded) {
            bySignature.put(entry.signature, entry);
            nextId = Math.max(nextId, entry.id + 1);
        }
    }
}
