package taskflow;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

/** REST layer: parses requests and maps results and errors to HTTP. Request bodies are form-encoded. */
public class ApiServer {
    private final TaskRepository repo;

    public ApiServer(TaskRepository repo) {
        this.repo = repo;
    }

    public HttpServer start(int port) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/tasks", this::handle);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
        return server;
    }

    private void handle(HttpExchange ex) throws IOException {
        try (ex) {
            try {
                route(ex);
            } catch (TaskException e) {
                send(ex, e.status, error(e.getMessage()));
            } catch (IllegalArgumentException e) {
                send(ex, 400, error("invalid request"));
            } catch (RuntimeException e) {
                e.printStackTrace();
                send(ex, 500, error("internal error"));
            }
        }
    }

    private void route(HttpExchange ex) throws IOException {
        String method = ex.getRequestMethod();
        String[] path = ex.getRequestURI().getPath().split("/"); // "", "tasks", id?
        if (path.length == 2 && method.equals("POST")) {
            Map<String, String> f = form(new String(ex.getRequestBody().readNBytes(10_000), StandardCharsets.UTF_8));
            send(ex, 201, repo.create(required(f, "title"), f.getOrDefault("assignee", "")).toJson());
        } else if (path.length == 2 && method.equals("GET")) {
            String s = form(ex.getRequestURI().getRawQuery()).get("status");
            String body = repo.list(s == null ? null : Task.Status.valueOf(s)).stream().map(Task::toJson)
                    .collect(Collectors.joining(",", "[", "]"));
            send(ex, 200, body);
        } else if (path.length == 3 && method.equals("GET")) {
            Task t = repo.find(Long.parseLong(path[2])).orElseThrow(() -> new TaskException(404, "task not found"));
            send(ex, 200, t.toJson());
        } else if (path.length == 3 && method.equals("PUT")) {
            Map<String, String> f = form(new String(ex.getRequestBody().readNBytes(10_000), StandardCharsets.UTF_8));
            Task.Status next = Task.Status.valueOf(required(f, "status"));
            int version = Integer.parseInt(required(f, "version"));
            send(ex, 200, repo.update(Long.parseLong(path[2]), old -> {
                if (old.version() != version) throw new TaskException(409, "task was changed by someone else");
                if (!old.status().canMoveTo(next)) throw new TaskException(422, "illegal status change");
                return old.withStatus(next);
            }).toJson());
        } else if (path.length == 3 && method.equals("DELETE")) {
            repo.delete(Long.parseLong(path[2]));
            send(ex, 204, "");
        } else {
            throw new TaskException(405, "unsupported route");
        }
    }

    private static String required(Map<String, String> f, String key) {
        String v = f.get(key);
        if (v == null || v.isBlank()) throw new TaskException(400, key + " is required");
        return v;
    }

    private static Map<String, String> form(String raw) {
        Map<String, String> out = new HashMap<>();
        if (raw == null) return out;
        for (String pair : raw.split("&")) {
            int i = pair.indexOf('=');
            if (i > 0) out.put(URLDecoder.decode(pair.substring(0, i), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(i + 1), StandardCharsets.UTF_8));
        }
        return out;
    }

    private static String error(String message) {
        return "{\"error\":\"" + Task.escape(message) + "\"}";
    }

    private static void send(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, status == 204 ? -1 : bytes.length);
        if (status != 204) ex.getResponseBody().write(bytes);
    }

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        new ApiServer(new TaskRepository(Path.of("tasks.journal"))).start(port);
        System.out.println("listening on http://127.0.0.1:" + port + "/tasks");
    }
}
