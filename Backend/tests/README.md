# Test harness

A test harness was created to support concurrency and async testing across all six JobKaki services. CI/CD and Service Virtualization are excluded for now. Application concurrency scenarios have not been added yet.

```mermaid
flowchart TD
    Harness[Test Harness] --> Scripts["Test Scripts: scripts/"]
    Scripts --> Unit["unit/: application unit tests"]
    Scripts --> Integration["integration/: application integration tests"]
    Scripts --> Checks["harness/: tests of the harness itself"]
    Harness --> Drivers["Test Driver: drivers/"]
    Harness --> Stubs["Stubs & Mocks: stubs/"]
    Harness --> Input["Input/Test Data: input/"]
    Harness --> Validators["Validators: validators/"]
    Harness --> Reporting["Reporting Tools: reporting/"]
    Harness --> Environment["Environment and execution controls: environment/"]
    Environment --> SUT["System Under Test: selected real JobKaki services"]
```

| Filename / folder | Responsibility |
| --- | --- |
| `scripts/unit/` | Application unit test scripts; initially empty. |
| `scripts/integration/` | Application integration test scripts; initially empty. |
| `scripts/harness/ConcurrentActionsTest.java` | Verify concurrent action coordination, result collection, failures, and polling behavior. |
| `scripts/harness/ServiceProcessTest.java` | Verify servlet/reactive child-process startup, logs, shutdown, and startup failure cleanup. |
| `scripts/harness/StubAiProviderTest.java` | Verify scripted responses, response gates, HTTP routing, and stub failures. |
| `scripts/harness/HarnessServicesIT.java` | Check real service wiring, configuration, discovery, authentication, and gateway routes. Requires Docker, packaged service JARs, and `-Dharness.services=true`. |
| `drivers/` | Reusable calls into the system under test; initially empty. |
| `stubs/StubHttpService.java` | Serve configured HTTP responses and capture incoming requests. |
| `stubs/StubAiProvider.java` | Script AI responses and errors, count calls, and pause responses with gates. |
| `input/` | Test data files, copied onto the test classpath by Maven; initially empty. |
| `validators/` | Shared assertions, including checks across shared state; initially empty. |
| `reporting/` | Code for collecting diagnostic evidence; initially empty. Generated output belongs under `target/`. |
| `environment/TestEnvironment.java` | Launch services individually or together through `startAll(ServiceJars)`; wire dependencies and clean up afterward. |
| `environment/ServiceJars.java` | Locate and validate the six packaged service JARs. |
| `environment/ServiceProcess.java` | Launch a service JVM, detect startup, capture logs, and stop or kill it. |
| `environment/TestIdentityProvider.java` | Start an isolated Keycloak realm with a test user and obtain signed tokens. |
| `environment/ConcurrentActions.java` | Coordinate a shared start for actions and collect their results in input order. |
| `environment/Await.java` | Wait for an observable condition within a deadline; does not establish execution order. |
| `pom.xml` | Configure test dependencies and execution. Surefire runs `*Test` classes; Failsafe runs `*IT` classes. |
| `target/` | Generated test reports and service logs, ignored by Git. Maven `clean` removes this folder. |

The System Under Test is the application code outside this folder, selected according to each test's scope.
