package scripts.harness;

import stubs.StubAiProvider;
import stubs.StubHttpService;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class StubAiProviderTest {
    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void pausedReplyDoesNotBlockOtherRequestsAndReturnsResponsesApiEnvelope() throws Exception {
        try (var provider = new StubAiProvider();
             var gate = provider.pauseAnalysis("{\"roleTitle\":\"Engineer\"}", Duration.ofSeconds(5))) {
            provider.enqueueFailure(429, "{\"error\":\"quota\"}");
            var paused = client.sendAsync(request(provider), HttpResponse.BodyHandlers.ofString());
            gate.awaitArrival(Duration.ofSeconds(2));
            assertFalse(paused.isDone());
            var other = client.send(request(provider), HttpResponse.BodyHandlers.ofString());
            assertEquals(429, other.statusCode());
            gate.release();
            var completed = paused.get(2, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(200, completed.statusCode());
            var body = new ObjectMapper().readTree(completed.body());
            assertEquals("completed", body.path("status").asString());
            assertEquals("{\"roleTitle\":\"Engineer\"}",
                    body.path("output").get(0).path("content").get(0).path("text").asString());
            provider.awaitCalls(2, Duration.ofSeconds(1));
            assertEquals(2, provider.callCount());
            assertEquals("{\"model\":\"stub\"}", provider.requests().get(0).body());
            provider.assertHealthy();
        }
    }

    @Test
    void unscriptedCallsFailInsteadOfReturningAnAccidentalSuccess() throws Exception {
        try (var provider = new StubAiProvider()) {
            assertEquals(503, client.send(request(provider), HttpResponse.BodyHandlers.ofString()).statusCode());
        }
    }

    @Test
    void httpStubMatchesExactRoutesAndReportsHandlerFailures() throws Exception {
        try (var stub = new StubHttpService()) {
            stub.route("GET", "/candidate", request -> new StubHttpService.Response(200, "{\"id\":1}"));
            stub.route("GET", "/broken", request -> { throw new IllegalStateException("broken fixture"); });
            var ok = client.send(HttpRequest.newBuilder(stub.baseUri().resolve("/candidate")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, ok.statusCode());
            assertEquals(404, client.send(HttpRequest.newBuilder(stub.baseUri().resolve("/candidate/other")).build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(500, client.send(HttpRequest.newBuilder(stub.baseUri().resolve("/broken")).build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode());
            assertThrows(AssertionError.class, stub::assertHealthy);
        }
    }

    private HttpRequest request(StubAiProvider provider) {
        return HttpRequest.newBuilder(java.net.URI.create(provider.baseUri() + "/responses"))
                .timeout(Duration.ofSeconds(5))
                .POST(HttpRequest.BodyPublishers.ofString("{\"model\":\"stub\"}")).build();
    }
}
