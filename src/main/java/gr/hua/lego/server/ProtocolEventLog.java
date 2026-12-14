package gr.hua.lego.server;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe bounded ring buffer capturing live TCP, UDP, HTTP, and system events
 * for the localhost-only Dev Admin Supervision Dashboard.
 */
public class ProtocolEventLog {

    private static final int MAX_EVENTS = 250;
    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

    public record Event(
            long id,
            String time,
            String transport,
            String level,
            String source,
            String message
    ) {}

    private final Deque<Event> events = new ArrayDeque<>(MAX_EVENTS);
    private final AtomicLong seq = new AtomicLong(0);
    private final long startedAtMillis = System.currentTimeMillis();

    public synchronized void record(String transport, String level, String source, String message) {
        if (events.size() >= MAX_EVENTS) {
            events.removeFirst();
        }
        events.addLast(new Event(
                seq.incrementAndGet(),
                TIME_FMT.format(Instant.now()),
                transport,
                level,
                source,
                message
        ));
    }

    public void info(String transport, String source, String message) {
        record(transport, "INFO", source, message);
    }

    public void warn(String transport, String source, String message) {
        record(transport, "WARN", source, message);
    }

    public void error(String transport, String source, String message) {
        record(transport, "ERROR", source, message);
    }

    public synchronized List<Event> getRecent(int limit) {
        List<Event> all = new ArrayList<>(events);
        int from = Math.max(0, all.size() - limit);
        List<Event> slice = new ArrayList<>(all.subList(from, all.size()));
        java.util.Collections.reverse(slice); // newest first
        return slice;
    }

    public synchronized void clear() {
        events.clear();
    }

    public long getTotalRecorded() {
        return seq.get();
    }

    public long getStartedAtMillis() {
        return startedAtMillis;
    }
}
