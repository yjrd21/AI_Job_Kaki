package scripts.harness;

import environment.Await;
import environment.ServiceJars;
import environment.TestEnvironment;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in wiring check: Maven rebuilds all service JARs before this phase; requires Docker. */
@EnabledIfSystemProperty(named = "harness.services", matches = "true")
class HarnessServicesIT {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void allServicesStartWithConfigurationDiscoveryAndAuthenticatedGatewayRouting() throws Exception {
        Path backend = Path.of(System.getProperty("harness.backend", "..")).toAbsolutePath().normalize();
        var jars = ServiceJars.fromBackend(backend);
        try (var environment = TestEnvironment.start(Path.of("target", "harness-logs"))) {
            var services = environment.startAll(jars);
            var config = get(services.configServer().baseUri().resolve("/job-service/default"), null);
            assertEquals(200, config.statusCode());
            assertFalse(json.readTree(config.body()).path("propertySources").isEmpty());

            String userPath = "/api/users/" + environment.identityProvider().userId();
            assertEquals(401, get(services.gateway().baseUri().resolve(userPath), null).statusCode());
            String token = environment.identityProvider().accessToken();
            // The gateway's discovery cache may refresh after registry readiness is observed.
            Await.until("gateway discovery", Duration.ofSeconds(30), () -> {
                var response = get(services.gateway().baseUri().resolve(userPath), token);
                if (response.statusCode() == 503) return false;
                assertEquals(200, response.statusCode(), response.body());
                assertEquals(environment.identityProvider().userId().toString(),
                        json.readTree(response.body()).path("id").asString());
                return true;
            });
            assertEquals(200, get(services.gateway().baseUri().resolve(userPath + "/jobs"), token).statusCode());
            assertEquals(404, get(services.gateway().baseUri().resolve("/api/job-analyses/" + UUID.randomUUID()),
                    token).statusCode());
            assertEquals(200, get(services.userService().baseUri().resolve(userPath), null).statusCode());
            environment.ai().assertHealthy();
        }
    }

    @Test
    void gatewayAlsoWorksWithoutConfigServerOrEureka() throws Exception {
        Path backend = Path.of(System.getProperty("harness.backend", "..")).toAbsolutePath().normalize();
        var jars = ServiceJars.fromBackend(backend);
        try (var environment = TestEnvironment.start(Path.of("target", "harness-logs"))) {
            environment.startUserService(jars.userService(), java.util.Map.of());
            environment.startJobService(jars.jobService(), java.util.Map.of());
            environment.startAiService(jars.aiService(), java.util.Map.of());
            var gateway = environment.startGateway(jars.gateway(), java.util.Map.of());
            String token = environment.identityProvider().accessToken();
            var response = get(gateway.baseUri().resolve("/api/users/" + environment.identityProvider().userId()), token);
            assertEquals(200, response.statusCode(), response.body());
            assertEquals(environment.identityProvider().userId().toString(),
                    json.readTree(response.body()).path("id").asString());
        }
    }

    private HttpResponse<String> get(URI uri, String token) {
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5));
        if (token != null) request.header("Authorization", "Bearer " + token);
        try {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("HTTP request failed: " + uri, failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("HTTP request interrupted: " + uri, interrupted);
        }
    }
}
