package environment;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.ObjectMapper;

/** Isolated Keycloak realm, public test client, and one user for authenticated requests. */
public final class TestIdentityProvider implements AutoCloseable {
    private static final String REALM = "jobkaki-tests";
    private static final UUID USER_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final String REALM_JSON = """
            {
              "realm": "jobkaki-tests", "enabled": true, "sslRequired": "none",
              "clients": [{
                "clientId": "harness", "enabled": true, "publicClient": true,
                "protocol": "openid-connect", "directAccessGrantsEnabled": true,
                "standardFlowEnabled": false
              }],
              "users": [{
                "id": "11111111-1111-4111-8111-111111111111",
                "username": "tester", "enabled": true, "emailVerified": true,
                "email": "tester@example.test", "firstName": "Test", "lastName": "User",
                "credentials": [{"type": "password", "value": "test-password", "temporary": false}]
              }]
            }
            """;

    private final GenericContainer<?> container;

    private TestIdentityProvider(GenericContainer<?> container) {
        this.container = container;
    }

    public static TestIdentityProvider start() {
        var container = new GenericContainer<>(DockerImageName.parse("quay.io/keycloak/keycloak:26.8.3"))
                .withExposedPorts(8080)
                .withCopyToContainer(Transferable.of(REALM_JSON), "/opt/keycloak/data/import/jobkaki-tests-realm.json")
                .withCommand("start-dev", "--import-realm", "--hostname-strict=false")
                .waitingFor(Wait.forHttp("/realms/" + REALM + "/.well-known/openid-configuration")
                        .forPort(8080).forStatusCode(200))
                .withStartupTimeout(Duration.ofMinutes(3));
        try {
            container.start();
            return new TestIdentityProvider(container);
        } catch (RuntimeException | Error failure) {
            try {
                container.close();
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    public URI issuerUri() {
        return URI.create("http://" + container.getHost() + ":" + container.getMappedPort(8080)
                + "/realms/" + REALM);
    }

    public UUID userId() {
        return USER_ID;
    }

    /** Requests a real signed token from the test realm; no gateway authentication bypass. */
    public String accessToken() throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create(issuerUri() + "/protocol/openid-connect/token"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "grant_type=password&client_id=harness&username=tester&password=test-password&scope=openid%20profile%20email"))
                .build();
        var response = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build()
                .send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("Test token request failed with HTTP " + response.statusCode());
        }
        String token = new ObjectMapper().readTree(response.body()).path("access_token").asString();
        if (token == null || token.isBlank()) throw new IllegalStateException("Test token response has no access_token");
        return token;
    }

    @Override
    public void close() {
        container.close();
    }
}
