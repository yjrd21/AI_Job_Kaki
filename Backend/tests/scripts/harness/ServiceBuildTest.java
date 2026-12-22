package scripts.harness;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ServiceBuildTest {
    @TempDir Path temporary;

    @Test
    void failedServiceBuildAbortsRemainingBuilds() throws Exception {
        Path backend = Files.createDirectory(temporary.resolve("backend with spaces"));
        Path calls = temporary.resolve("build-calls.txt");
        Path maven = temporary.resolve("fake maven");
        Files.writeString(maven, """
                #!/bin/sh
                set -eu
                printf '%s\\n' "$*" >> "$HARNESS_BUILD_CALLS"
                for argument do
                    case "$argument" in
                        */jobservice/pom.xml) exit 17 ;;
                    esac
                done
                """);
        assertTrue(maven.toFile().setExecutable(true));
        Path script = Path.of(System.getProperty("basedir", "Backend/tests"),
                "environment", "build-services.sh").toAbsolutePath();
        var builder = new ProcessBuilder("sh", script.toString(), backend.toString(), maven.toString())
                .redirectErrorStream(true).redirectOutput(temporary.resolve("build.log").toFile());
        builder.environment().put("HARNESS_BUILD_CALLS", calls.toString());
        var process = builder.start();
        try {
            assertTrue(process.waitFor(10, TimeUnit.SECONDS), "Build runner must terminate on failure");
            assertEquals(17, process.exitValue(), "The failed build's exit code must propagate");
            var invocations = Files.readAllLines(calls);
            assertTrue(invocations.get(invocations.size() - 1).contains("/jobservice/pom.xml"));
            assertTrue(invocations.stream().noneMatch(call -> call.contains("/aiservice/pom.xml")
                    || call.contains("/gateway/pom.xml")), "Later services must not build after a failure");
        } finally {
            process.destroyForcibly();
        }
    }
}
