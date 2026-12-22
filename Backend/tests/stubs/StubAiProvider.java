package stubs;

import environment.Await;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.ObjectMapper;

/** Scripts the Responses API used by OpenAIAnalysisClient, without provider calls. */
public final class StubAiProvider implements AutoCloseable {
    private final StubHttpService http = new StubHttpService();
    private final ConcurrentLinkedQueue<StubHttpService.Handler> replies = new ConcurrentLinkedQueue<>();
    private final ObjectMapper json = new ObjectMapper();

    public StubAiProvider() throws IOException {
        http.route("POST", "/v1/responses", request -> {
            var reply = replies.poll();
            return reply == null ? new StubHttpService.Response(503, "{\"error\":\"No scripted AI response\"}")
                    : reply.handle(request);
        });
    }

    public URI baseUri() {
        return http.baseUri().resolve("/v1");
    }

    public int callCount() {
        return (int) http.requests().stream()
                .filter(request -> request.method().equals("POST") && request.uri().getPath().equals("/v1/responses"))
                .count();
    }

    public void awaitCalls(int count, Duration timeout) throws InterruptedException {
        Await.until(count + " AI calls", timeout, () -> callCount() >= count);
    }

    public List<StubHttpService.Request> requests() {
        return http.requests();
    }

    public void enqueueAnalysis(String analysisJson) {
        var response = completed(analysisJson);
        replies.add(request -> response);
    }

    public void enqueueFailure(int status, String body) {
        if (status < 400 || status > 599) throw new IllegalArgumentException("Expected an HTTP error status");
        replies.add(request -> new StubHttpService.Response(status, body));
    }

    /** The returned gate pauses just the next scripted reply, with a bounded hold. */
    public Gate pauseAnalysis(String analysisJson, Duration maximumHold) {
        if (maximumHold.isZero() || maximumHold.isNegative()) {
            throw new IllegalArgumentException("Maximum hold must be positive");
        }
        Gate gate = new Gate();
        var response = completed(analysisJson);
        replies.add(request -> {
            gate.arrived.countDown();
            if (!gate.released.await(maximumHold.toNanos(), TimeUnit.NANOSECONDS)) {
                throw new IllegalStateException("AI response gate was not released within " + maximumHold);
            }
            return response;
        });
        return gate;
    }

    private StubHttpService.Response completed(String analysisJson) {
        String body = json.writeValueAsString(Map.of("status", "completed", "output", List.of(
                Map.of("type", "message", "content", List.of(
                        Map.of("type", "output_text", "text", analysisJson))))));
        return new StubHttpService.Response(200, body);
    }

    public void assertHealthy() {
        http.assertHealthy();
    }

    @Override
    public void close() {
        http.close();
    }

    public static final class Gate implements AutoCloseable {
        private final CountDownLatch arrived = new CountDownLatch(1);
        private final CountDownLatch released = new CountDownLatch(1);

        private Gate() {}

        public void awaitArrival(Duration timeout) throws InterruptedException {
            if (!arrived.await(timeout.toNanos(), TimeUnit.NANOSECONDS)) {
                throw new AssertionError("No AI request reached the response gate within " + timeout);
            }
        }

        public void release() {
            released.countDown();
        }

        @Override
        public void close() {
            release();
        }
    }
}
