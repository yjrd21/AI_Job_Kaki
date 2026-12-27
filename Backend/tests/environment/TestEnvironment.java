package environment;

import stubs.StubAiProvider;
import stubs.StubHttpService;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/** Isolated dependencies and optional service JVMs, owned by one orchestration thread. */
public final class TestEnvironment implements AutoCloseable {
    public record ServiceStack(ServiceProcess configServer, ServiceProcess eureka, ServiceProcess gateway,
                               ServiceProcess jobService, ServiceProcess userService, ServiceProcess aiService) {}

    private final List<AutoCloseable> resources = new ArrayList<>();
    private final Path logDirectory;
    private final String namespace = "it_" + UUID.randomUUID().toString().replace("-", "");
    private GenericContainer<?> mongo;
    private GenericContainer<?> rabbit;
    private GenericContainer<?> postgres;
    private TestIdentityProvider identity;
    private ServiceProcess configServer;
    private ServiceProcess eureka;
    private ServiceProcess userService;
    private ServiceProcess jobService;
    private ServiceProcess aiService;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private StubAiProvider ai;
    private StubHttpService candidates;
    private int instances;
    private boolean closed;

    private TestEnvironment(Path logDirectory) {
        this.logDirectory = logDirectory.resolve(namespace);
    }

    public static TestEnvironment start(Path logDirectory) throws Exception {
        var environment = new TestEnvironment(logDirectory);
        try {
            environment.mongo = environment.own(new GenericContainer<>(DockerImageName.parse("mongo:9.0.9"))
                    .withExposedPorts(27017)
                    .waitingFor(Wait.forLogMessage(".*Waiting for connections.*", 1))
                    .withStartupTimeout(Duration.ofMinutes(2)));
            environment.mongo.start();
            environment.rabbit = environment.own(new GenericContainer<>(DockerImageName.parse("rabbitmq:4.4.2-management"))
                    .withEnv("RABBITMQ_DEFAULT_USER", "integration")
                    .withEnv("RABBITMQ_DEFAULT_PASS", "integration")
                    .withExposedPorts(5672, 15672)
                    .waitingFor(Wait.forLogMessage(".*Server startup complete.*", 1))
                    .withStartupTimeout(Duration.ofMinutes(2)));
            environment.rabbit.start();
            environment.ai = environment.own(new StubAiProvider());
            environment.candidates = environment.own(new StubHttpService());
            return environment;
        } catch (Exception | Error failure) {
            try {
                environment.close();
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    public StubAiProvider ai() {
        return ai;
    }

    /** Register candidate retrieval routes before submitting jobs. */
    public StubHttpService candidates() {
        return candidates;
    }

    public String mongoUri(String database) {
        return "mongodb://" + mongo.getHost() + ":" + mongo.getMappedPort(27017) + "/" + database;
    }

    public String jobDatabase() {
        return namespace + "_jobs";
    }

    public String aiDatabase() {
        return namespace + "_ai";
    }

    /** Connection/topology settings for future broker publishing and assertions. */
    public Map<String, String> rabbitProperties() {
        return Map.of(
                "spring.rabbitmq.host", rabbit.getHost(),
                "spring.rabbitmq.port", rabbit.getMappedPort(5672).toString(),
                "spring.rabbitmq.username", "integration",
                "spring.rabbitmq.password", "integration",
                "rabbitmq.exchange.name", namespace + ".exchange",
                "rabbitmq.queue.analysis-name", namespace + ".analysis",
                "rabbitmq.queue.status-name", namespace + ".status",
                "rabbitmq.routing.analysis-key", "job.analysis",
                "rabbitmq.routing.status-key", "job.status");
    }

    public java.net.URI rabbitManagementUri() {
        return java.net.URI.create("http://" + rabbit.getHost() + ":" + rabbit.getMappedPort(15672));
    }

    public ServiceProcess startJobService(Path jar, Map<String, String> overrides) throws Exception {
        var properties = databaseProperties(jobDatabase());
        properties.put("spring.application.name", "job-service");
        properties.put("services.user.base-url", userService == null
                ? candidates.baseUri().toString() : userService.baseUri().toString());
        properties.putAll(overrides);
        jobService = launch("job", jar, properties);
        return jobService;
    }

    public ServiceProcess startAiService(Path jar, Map<String, String> overrides) throws Exception {
        var properties = databaseProperties(aiDatabase());
        properties.put("spring.application.name", "ai-service");
        properties.put("openai.api-key", "integration-test-only");
        properties.put("openai.base-url", ai.baseUri().toString());
        properties.put("openai.model", "stub-model");
        properties.putAll(overrides);
        aiService = launch("ai", jar, properties);
        return aiService;
    }

    /** Starts PostgreSQL only when User Service is requested. */
    public ServiceProcess startUserService(Path jar, Map<String, String> overrides) throws Exception {
        ensureOpen();
        if (postgres == null) {
            var container = own(new GenericContainer<>(DockerImageName.parse("postgres:19.0-alpine"))
                    .withEnv("POSTGRES_DB", namespace + "_users")
                    .withEnv("POSTGRES_USER", "integration")
                    .withEnv("POSTGRES_PASSWORD", "integration")
                    .withExposedPorts(5432)
                    .waitingFor(Wait.forListeningPort())
                    .withStartupTimeout(Duration.ofMinutes(2)));
            container.start();
            postgres = container;
        }
        var properties = new HashMap<String, String>();
        properties.put("spring.application.name", "user-service");
        properties.put("spring.datasource.url", "jdbc:postgresql://" + postgres.getHost() + ":"
                + postgres.getMappedPort(5432) + "/" + namespace + "_users");
        properties.put("spring.datasource.username", "integration");
        properties.put("spring.datasource.password", "integration");
        properties.put("spring.jpa.hibernate.ddl-auto", "update");
        properties.putAll(overrides);
        userService = launch("user", jar, properties);
        return userService;
    }

    /** Start before application services to enable real discovery for those instances. */
    public ServiceProcess startEureka(Path jar, Map<String, String> overrides) throws Exception {
        requireRunning(configServer, "Config Server");
        requireNotRunning(eureka, "Eureka");
        eureka = null;
        var properties = new HashMap<String, String>();
        properties.put("spring.application.name", "eureka");
        properties.put("eureka.client.enabled", "true");
        properties.put("eureka.client.register-with-eureka", "false");
        properties.put("eureka.client.fetch-registry", "false");
        // The real HTTP port is assigned later. Identify this bootstrap URL as self,
        // so Eureka has a valid URL but creates no external replication peers.
        properties.put("eureka.client.service-url.defaultZone", "http://127.0.0.1:0/eureka/");
        properties.put("eureka.server.my-url", "http://127.0.0.1:0/eureka/");
        properties.put("eureka.server.enable-self-preservation", "false");
        properties.put("eureka.server.use-read-only-response-cache", "false");
        properties.putAll(overrides);
        eureka = launch("eureka", jar, properties);
        awaitHttp(eureka, "/eureka/apps");
        return eureka;
    }

    /** Later service launches import configuration from this server. */
    public ServiceProcess startConfigServer(Path jar, Map<String, String> overrides) throws Exception {
        requireNotRunning(configServer, "Config Server");
        configServer = null;
        var properties = new HashMap<String, String>();
        properties.put("spring.application.name", "config-server");
        properties.put("spring.profiles.active", "native");
        // The harness supplies service settings explicitly; a marker verifies remote imports
        // without copying production YAML or requiring private repository credentials.
        Path configDirectory = Files.createDirectories(logDirectory.resolve("config"));
        Files.writeString(configDirectory.resolve("application.properties"),
                "harness.config-source=isolated-test-fixture\n");
        properties.put("spring.cloud.config.server.native.search-locations",
                configDirectory.toAbsolutePath().toUri().toString());
        properties.putAll(overrides);
        configServer = launch("config", jar, properties);
        awaitHttp(configServer, "/job-service/default");
        return configServer;
    }

    /** Starts Keycloak only when requested or needed by the gateway. */
    public TestIdentityProvider identityProvider() {
        ensureOpen();
        if (identity == null) identity = own(TestIdentityProvider.start());
        return identity;
    }

    /** Requires the three application services; uses Eureka when started, otherwise static discovery. */
    public ServiceProcess startGateway(Path jar, Map<String, String> overrides) throws Exception {
        requireRunning(userService, "User Service");
        requireRunning(jobService, "Job Service");
        requireRunning(aiService, "AI Service");
        URI issuer = identityProvider().issuerUri();
        var properties = new HashMap<String, String>();
        properties.put("spring.application.name", "api-gateway");
        properties.put("spring.security.oauth2.resourceserver.jwt.issuer-uri", issuer.toString());
        properties.put("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", issuer + "/protocol/openid-connect/certs");
        properties.put("cors.allowed-origins", "http://localhost:5173");
        gatewayRoute(properties, 0, "job-service", "JOB-SERVICE", "/api/users/*/jobs/**", jobService);
        gatewayRoute(properties, 1, "user-service", "USER-SERVICE", "/api/users/**", userService);
        gatewayRoute(properties, 2, "ai-service", "AI-SERVICE", "/api/job-analyses/**", aiService);
        properties.putAll(overrides);
        var gateway = launch("gateway", jar, properties);
        if (eureka != null) {
            awaitRegistration("USER-SERVICE", userService);
            awaitRegistration("JOB-SERVICE", jobService);
            awaitRegistration("AI-SERVICE", aiService);
        }
        return gateway;
    }

    /** Starts all six services in dependency order. The enclosing environment owns cleanup. */
    public ServiceStack startAll(ServiceJars jars) throws Exception {
        var config = startConfigServer(jars.configServer(), Map.of());
        var registry = startEureka(jars.eureka(), Map.of());
        var user = startUserService(jars.userService(), Map.of());
        var job = startJobService(jars.jobService(), Map.of());
        var worker = startAiService(jars.aiService(), Map.of());
        var gateway = startGateway(jars.gateway(), Map.of());
        return new ServiceStack(config, registry, gateway, job, user, worker);
    }

    private void gatewayRoute(Map<String, String> properties, int index, String routeId,
                              String serviceId, String path, ServiceProcess service) {
        String prefix = "spring.cloud.gateway.server.webflux.routes[" + index + "]";
        properties.put(prefix + ".id", routeId);
        properties.put(prefix + ".uri", "lb://" + serviceId);
        properties.put(prefix + ".predicates[0]", "Path=" + path);
        if (eureka == null) {
            properties.put("spring.cloud.discovery.client.simple.instances." + serviceId + "[0].uri",
                    service.baseUri().toString());
        }
    }

    /** Observes registration of this particular instance; does not establish task execution order. */
    public void awaitRegistration(String serviceId, ServiceProcess service) throws InterruptedException {
        requireRunning(eureka, "Eureka");
        URI uri = eureka.baseUri().resolve("/eureka/apps/" + serviceId);
        Await.until(serviceId + " registration", Duration.ofSeconds(45), () -> {
            requireRunning(service, serviceId);
            requireRunning(eureka, "Eureka");
            var response = get(uri);
            if (response == null || response.statusCode() != 200) return false;
            var instances = new tools.jackson.databind.ObjectMapper().readTree(response.body())
                    .path("application").path("instance");
            for (var instance : instances) {
                if (instance.path("port").path("$").asInt() == service.baseUri().getPort()
                        && "UP".equals(instance.path("status").asString())) return true;
            }
            return false;
        });
    }

    private void awaitHttp(ServiceProcess service, String path) throws InterruptedException {
        Await.until("HTTP endpoint " + service.baseUri() + path, Duration.ofSeconds(30), () -> {
            requireRunning(service, "Service");
            var response = get(service.baseUri().resolve(path));
            return response != null && response.statusCode() == 200;
        });
    }

    private HttpResponse<String> get(URI uri) {
        try {
            return http.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(2))
                    .header("Accept", "application/json").build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException unavailable) {
            return null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted waiting for " + uri, interrupted);
        }
    }

    private void requireNotRunning(ServiceProcess service, String name) {
        ensureOpen();
        if (service != null && service.isAlive()) throw new IllegalStateException(name + " is already running");
    }

    private void requireRunning(ServiceProcess service, String name) {
        ensureOpen();
        if (service == null) throw new IllegalStateException("Start " + name + " first");
        if (!service.isAlive()) throw new IllegalStateException(name + " exited; log: " + service.logFile());
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Test environment is closed");
    }

    private Map<String, String> databaseProperties(String database) {
        var properties = new HashMap<>(rabbitProperties());
        // The services' custom MongoConfig consumes spring.data.mongodb.uri.
        properties.put("spring.data.mongodb.uri", mongoUri(database));
        properties.put("spring.data.mongodb.database", database);
        // Spring Boot 4 Mongo auto-configuration uses spring.mongodb.*.
        properties.put("spring.mongodb.uri", mongoUri(database));
        properties.put("spring.mongodb.database", database);
        return properties;
    }

    private ServiceProcess launch(String name, Path jar, Map<String, String> properties) throws Exception {
        ensureOpen();
        var settings = new HashMap<String, String>();
        if (configServer != null) {
            requireRunning(configServer, "Config Server");
            settings.put("spring.cloud.config.enabled", "true");
            settings.put("spring.config.import", "configserver:" + configServer.baseUri());
        }
        if (eureka != null) {
            requireRunning(eureka, "Eureka");
            settings.put("eureka.client.enabled", "true");
            settings.put("eureka.client.service-url.defaultZone", eureka.baseUri() + "/eureka/");
            settings.put("eureka.client.registry-fetch-interval-seconds", "1");
            settings.put("eureka.client.initial-instance-info-replication-interval-seconds", "1");
            settings.put("eureka.instance.prefer-ip-address", "true");
            settings.put("eureka.instance.ip-address", "127.0.0.1");
            settings.put("eureka.instance.instance-id", name + ":" + UUID.randomUUID());
        }
        settings.putAll(properties);
        return own(ServiceProcess.start(jar, settings,
                logDirectory.resolve(name + "-" + (++instances) + ".log"), Duration.ofSeconds(60)));
    }

    private <T extends AutoCloseable> T own(T resource) {
        resources.add(resource);
        return resource;
    }

    /** Closes owned resources in reverse startup order, including after partial startup. */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        RuntimeException failure = null;
        for (int index = resources.size() - 1; index >= 0; index--) {
            try {
                resources.get(index).close();
            } catch (Exception exception) {
                if (failure == null) failure = new IllegalStateException("Test environment cleanup failed");
                failure.addSuppressed(exception);
            }
        }
        resources.clear();
        if (failure != null) throw failure;
    }
}
