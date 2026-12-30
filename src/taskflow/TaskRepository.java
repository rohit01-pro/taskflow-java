package taskflow;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.UnaryOperator;

/** Thread-safe store backed by an append-only journal that is replayed on start. */
public class TaskRepository {
    private final Map<Long, Task> tasks = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();
    private final Path journal;

    public TaskRepository(Path journal) throws IOException {
        this.journal = journal;
        if (Files.exists(journal)) replay();
    }

    private void replay() throws IOException {
        String data = Files.readString(journal);
        int complete = data.lastIndexOf('\n') + 1; // a crash can leave a half-written last line
        for (String line : data.substring(0, complete).split("\n")) {
            if (line.isEmpty()) continue;
            String[] p = line.split("\t", -1);
            long id = Long.parseLong(p[1]);
            ids.accumulateAndGet(id, Math::max);
            if (p[0].equals("DEL")) tasks.remove(id);
            else tasks.put(id, new Task(id, decode(p[2]), decode(p[3]), Task.Status.valueOf(p[4]), Integer.parseInt(p[5])));
        }
        if (complete < data.length()) Files.writeString(journal, data.substring(0, complete));
    }

    public Task create(String title, String assignee) {
        Task t = new Task(ids.incrementAndGet(), title, assignee, Task.Status.TODO, 1);
        tasks.compute(t.id(), (k, old) -> { append(put(t)); return t; });
        return t;
    }

    /** Atomically replaces one task; the change function may throw to abort. */
    public Task update(long id, UnaryOperator<Task> change) {
        Task result = tasks.computeIfPresent(id, (k, old) -> {
            Task next = change.apply(old);
            append(put(next));
            return next;
        });
        if (result == null) throw new TaskException(404, "task not found");
        return result;
    }

    public void delete(long id) {
        boolean[] found = {false};
        tasks.computeIfPresent(id, (k, old) -> { append("DEL\t" + id); found[0] = true; return null; });
        if (!found[0]) throw new TaskException(404, "task not found");
    }

    public Optional<Task> find(long id) {
        return Optional.ofNullable(tasks.get(id));
    }

    public List<Task> list(Task.Status status) {
        return tasks.values().stream().filter(t -> status == null || t.status() == status)
                .sorted(Comparator.comparingLong(Task::id)).toList();
    }

    private static String put(Task t) {
        return String.join("\t", "PUT", Long.toString(t.id()), encode(t.title()), encode(t.assignee()),
                t.status().name(), Integer.toString(t.version()));
    }

    private static String encode(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    private static String decode(String s) {
        return new String(Base64.getDecoder().decode(s), StandardCharsets.UTF_8);
    }

    private synchronized void append(String line) {
        try {
            Files.writeString(journal, line + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
