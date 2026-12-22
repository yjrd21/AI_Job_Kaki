package environment;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Runs an executable Spring Boot JAR in its own JVM and preserves its console log. */
public final class ServiceProcess implements AutoCloseable {
    private static final Pattern PORT = Pattern.compile("(?:Tomcat|Netty) started on port (\\d+)");
    private final Process process;
    private final Path logFile;
    private URI baseUri;

    private ServiceProcess(Process process, Path logFile) {
        this.process = process;
        this.logFile = logFile;
    }

    public static ServiceProcess start(Path jar, Map<String, String> properties, Path logFile,
            Duration startupTimeout) throws IOException, InterruptedException {
        if (!Files.isRegularFile(jar)) throw new IllegalArgumentException("Build the service JAR first: " + jar);
        if (properties.containsKey("spring.config.location")) {
            throw new IllegalArgumentException("The helper owns spring.config.location to isolate configuration");
        }
        Path absoluteLog = logFile.toAbsolutePath();
        Files.createDirectories(absoluteLog.getParent());
        // An empty config replaces application.yml, including local .env/config-server imports.
        Path config = Files.createTempFile(absoluteLog.getParent(), "service-", ".properties");
        var settings = new java.util.TreeMap<String, String>();
        settings.put("server.port", "0");
        settings.put("server.address", "127.0.0.1");
        settings.put("spring.cloud.config.enabled", "false");
        settings.put("eureka.client.enabled", "false");
        settings.put("spring.output.ansi.enabled", "never");
        settings.putAll(properties);
        var command = new ArrayList<String>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-jar");
        command.add(jar.toAbsolutePath().toString());
        command.add("--spring.config.location=" + config.toUri());
        settings.forEach((key, value) -> command.add("--" + key + "=" + value));
        ServiceProcess service = null;
        try {
            var process = new ProcessBuilder(command).redirectErrorStream(true)
                    .redirectOutput(absoluteLog.toFile()).start();
            service = new ServiceProcess(process, absoluteLog);
            ServiceProcess running = service;
            Await.until("service startup (log: " + absoluteLog + ")", startupTimeout, () -> {
                if (!running.isAlive()) {
                    throw new IllegalStateException("Service exited with code " + process.exitValue()
                            + "; log: " + absoluteLog + "\n" + running.logs());
                }
                String log = running.logs();
                var match = PORT.matcher(log);
                if (match.find() && log.contains("Started ")) {
                    running.baseUri = URI.create("http://127.0.0.1:" + match.group(1));
                    return true;
                }
                return false;
            });
            return service;
        } catch (IOException | InterruptedException | RuntimeException | Error failure) {
            if (service != null) service.close();
            throw failure;
        } finally {
            Files.deleteIfExists(config);
        }
    }

    public URI baseUri() {
        return baseUri;
    }

    public boolean isAlive() {
        return process.isAlive();
    }

    public Path logFile() {
        return logFile;
    }

    public String logs() {
        try {
            return Files.readString(logFile);
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot read service log: " + logFile, failure);
        }
    }

    /** Abrupt termination for future crash/recovery scenarios. */
    public void kill() throws InterruptedException {
        process.destroyForcibly();
        if (!process.waitFor(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Service did not terminate; log: " + logFile);
        }
    }

    @Override
    public void close() {
        process.destroy();
        try {
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                if (!process.waitFor(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Service did not terminate; log: " + logFile);
                }
            }
        } catch (InterruptedException interrupted) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }
}
