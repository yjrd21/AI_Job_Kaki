package scripts.harness;

import environment.ServiceProcess;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ServiceProcessTest {
    @TempDir Path temporary;

    @Test
    void discoversPortRetainsLogsAndStopsChildJvm() throws Exception {
        ServiceProcess process;
        try (var running = ServiceProcess.start(fixtureJar(), Map.of(), temporary.resolve("service.log"),
                Duration.ofSeconds(5))) {
            process = running;
            assertTrue(running.isAlive());
            assertTrue(running.baseUri().getPort() > 0);
            assertTrue(running.logs().contains("Started Fixture"));
        }
        assertFalse(process.isAlive());
        assertTrue(Files.isRegularFile(process.logFile()));
    }

    @Test
    void earlyExitReportsItsCodeAndLog() throws Exception {
        Path jar = fixtureJar();
        var failure = assertThrows(IllegalStateException.class, () -> ServiceProcess.start(jar,
                Map.of("fixture.exit", "true"), temporary.resolve("failed.log"), Duration.ofSeconds(5)));
        assertTrue(failure.getMessage().contains("code 7"));
        assertTrue(failure.getMessage().contains("fixture startup failed"));
    }

    @Test
    void discoversReactiveNettyServerPort() throws Exception {
        try (var running = ServiceProcess.start(fixtureJar(), Map.of("fixture.netty", "true"),
                temporary.resolve("netty.log"), Duration.ofSeconds(5))) {
            assertTrue(running.baseUri().getPort() > 0);
            assertTrue(running.logs().contains("Netty started on port"));
        }
    }

    @Test
    void startupTimeoutTerminatesChildJvm() throws Exception {
        Path jar = fixtureJar();
        Path log = temporary.resolve("timeout.log");
        assertThrows(AssertionError.class, () -> ServiceProcess.start(jar, Map.of("fixture.silent", "true"),
                log, Duration.ofSeconds(1)));
        long pid = Long.parseLong(Files.readString(log).lines().findFirst().orElseThrow());
        assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false));
    }

    private Path fixtureJar() throws Exception {
        var manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, Fixture.class.getName());
        Path jar = temporary.resolve("fixture.jar");
        String resource = Fixture.class.getName().replace('.', '/') + ".class";
        try (var output = new JarOutputStream(Files.newOutputStream(jar), manifest);
             var bytes = Fixture.class.getClassLoader().getResourceAsStream(resource)) {
            output.putNextEntry(new JarEntry(resource));
            bytes.transferTo(output);
            output.closeEntry();
        }
        return jar;
    }

    /** Synthetic executable used only to verify child-process lifecycle, without Docker. */
    public static class Fixture {
        public static void main(String[] args) throws Exception {
            System.out.println(ProcessHandle.current().pid());
            if (Arrays.asList(args).contains("--fixture.exit=true")) {
                System.out.println("fixture startup failed");
                System.exit(7);
            }
            try (var socket = new java.net.ServerSocket(0)) {
                if (!Arrays.asList(args).contains("--fixture.silent=true")) {
                    String server = Arrays.asList(args).contains("--fixture.netty=true") ? "Netty" : "Tomcat";
                    System.out.println(server + " started on port " + socket.getLocalPort());
                    System.out.println("Started Fixture");
                }
                new java.util.concurrent.CountDownLatch(1).await();
            }
        }
    }
}
