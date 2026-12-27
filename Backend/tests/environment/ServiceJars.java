package environment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Explicit executable JARs for the six services; no implicit builds or process reuse. */
public record ServiceJars(Path configServer, Path eureka, Path gateway, Path jobService,
                          Path userService, Path aiService) {
    public ServiceJars {
        for (Path jar : List.of(configServer, eureka, gateway, jobService, userService, aiService)) {
            if (!Files.isRegularFile(jar)) {
                throw new IllegalArgumentException("Build the service JAR first: " + jar);
            }
        }
    }

    /** Uses the current projects' artifact names and versions under a Backend directory. */
    public static ServiceJars fromBackend(Path backend) {
        return new ServiceJars(jar(backend, "configserver"), jar(backend, "eureka"),
                jar(backend, "gateway"), jar(backend, "jobservice"),
                jar(backend, "userservice"), jar(backend, "aiservice"));
    }

    private static Path jar(Path backend, String service) {
        return backend.resolve(service + "/target/" + service + "-0.0.1-SNAPSHOT.jar");
    }
}
