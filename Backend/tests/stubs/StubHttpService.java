package stubs;

import environment.Await;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** Local HTTP stub with exact routes, concurrent handlers, and captured requests. */
public final class StubHttpService implements AutoCloseable {
    public record Request(String method, URI uri, String body) {}
    public record Response(int status, String body) {}

    @FunctionalInterface
    public interface Handler {
        Response handle(Request request) throws Exception;
    }

    private final HttpServer server;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Map<String, Handler> routes = new ConcurrentHashMap<>();
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final List<Exception> failures = new CopyOnWriteArrayList<>();

    public StubHttpService() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(executor);
        server.createContext("/", exchange -> {
            try (exchange) {
                Request request = new Request(exchange.getRequestMethod(), exchange.getRequestURI(),
                        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                requests.add(request);
                Handler handler = routes.get(request.method() + " " + request.uri().getPath());
                Response response;
                try {
                    response = handler == null ? new Response(404, "{\"error\":\"No stub route\"}")
                            : handler.handle(request);
                } catch (Exception failure) {
                    failures.add(failure);
                    if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
                    response = new Response(500, "{\"error\":\"Stub handler failed\"}");
                }
                byte[] body = response.body().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(response.status(), body.length);
                exchange.getResponseBody().write(body);
            } catch (IOException failure) {
                failures.add(failure);
            }
        });
        server.start();
    }

    public URI baseUri() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    public void route(String method, String path, Handler handler) {
        routes.put(method + " " + path, handler);
    }

    public List<Request> requests() {
        return List.copyOf(requests);
    }

    public void awaitRequests(int count, Duration timeout) throws InterruptedException {
        Await.until(count + " HTTP requests", timeout, () -> requests.size() >= count);
    }

    public void assertHealthy() {
        if (!failures.isEmpty()) throw new AssertionError("HTTP stub failed", failures.get(0));
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
