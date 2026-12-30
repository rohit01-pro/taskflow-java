package taskflow;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Dependency-free unit and integration tests. Exits non-zero on the first failure. */
public class AllTests {
    static int passed;

    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        passed++;
        System.out.println("PASS " + name);
    }

    static final HttpClient client = HttpClient.newHttpClient();

    static HttpResponse<String> call(String base, String method, String path, String body) throws Exception {
        var req = HttpRequest.newBuilder(URI.create(base + path))
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build();
        return client.send(req, HttpResponse.BodyHandlers.ofString());
    }

    public static void main(String[] args) throws Exception {
        Path file = Files.createTempFile("tasks", ".journal");
        var repo = new TaskRepository(file);
        var server = new ApiServer(repo).start(0);
        String base = "http://127.0.0.1:" + server.getAddress().getPort();

        check(call(base, "POST", "/tasks", "title=Fix+%22login%22&assignee=asha").statusCode() == 201, "create returns 201");
        check(call(base, "GET", "/tasks/1", "").body().contains("Fix \\\"login\\\""), "JSON output is escaped");
        check(call(base, "POST", "/tasks", "assignee=x").statusCode() == 400, "missing title is rejected");
        check(call(base, "GET", "/tasks/abc", "").statusCode() == 400, "bad id is rejected");
        check(call(base, "GET", "/tasks/99", "").statusCode() == 404, "unknown task is 404");
        check(call(base, "PUT", "/tasks/1", "status=DONE&version=1").statusCode() == 422, "workflow cannot skip a step");
        check(call(base, "PUT", "/tasks/1", "status=IN_PROGRESS&version=1").statusCode() == 200, "valid status change");
        check(call(base, "PUT", "/tasks/1", "status=DONE&version=1").statusCode() == 409, "stale version is a conflict");
        check(call(base, "GET", "/tasks?status=IN_PROGRESS", "").body().contains("\"id\":1"), "filter by status");

        // 100 clients try to change the same version at once: exactly one may win
        call(base, "POST", "/tasks", "title=race");
        var wins = new AtomicInteger();
        var conflicts = new AtomicInteger();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var jobs = new ArrayList<Future<?>>();
            for (int i = 0; i < 100; i++) {
                jobs.add(pool.submit(() -> {
                    int code = call(base, "PUT", "/tasks/2", "status=IN_PROGRESS&version=1").statusCode();
                    if (code == 200) wins.incrementAndGet();
                    if (code == 409) conflicts.incrementAndGet();
                    return null;
                }));
            }
            for (var j : jobs) j.get();
        }
        check(wins.get() == 1 && conflicts.get() == 99, "100 concurrent updates: 1 success, 99 conflicts");

        check(call(base, "DELETE", "/tasks/2", "").statusCode() == 204, "delete returns 204");
        server.stop(0);

        Files.writeString(file, "PUT\t7\tbroken", StandardOpenOption.APPEND); // simulate a crash mid-write
        var restored = new TaskRepository(file);
        check(restored.find(1).orElseThrow().version() == 2 && restored.find(2).isEmpty(), "state survives restart");
        check(restored.create("next", "").id() == 3, "torn journal line ignored and ids continue");
        check(new TaskRepository(file).find(3).isPresent(), "journal stays valid after recovery");
        Files.delete(file);
        System.out.println(passed + " checks passed");
        System.exit(0);
    }
}
