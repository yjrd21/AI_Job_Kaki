# Test harness

A test harness was created to support concurrency and async testing across all six JobKaki services. GitHub Actions runs the test suites on pushes and pull requests. Deployment and Service Virtualization are excluded for now. Application concurrency scenarios have not been added yet.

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

| Folder | Responsibility |
| --- | --- |
| `scripts/` | Test cases for application units, integrations, and the harness itself. |
| `drivers/` | Reusable calls into the system under test; initially empty. |
| `stubs/` | Controlled dependency responses, errors, request capture, and response gates. |
| `input/` | Test data files copied onto the test classpath; initially empty. |
| `validators/` | Shared assertions, including checks across shared state; initially empty. |
| `reporting/` | Code for collecting diagnostic evidence; initially empty. |
| `environment/` | Service builds, startup, configuration, dependencies, execution controls, and cleanup. |
| `target/` | Generated reports and service logs, ignored by Git and removed by Maven `clean`. |

The System Under Test is the application code outside this folder, selected according to each test's scope.

Full-service checks use an isolated native Config Server repository generated under the run's log directory. It contains only a shared test marker; service settings are supplied by the harness. These checks do not require GitHub credentials or duplicate production configuration. Private Git repository access is verified separately.

## Run / Instructions

Run the following commands from the repository root (`jobKaki`). Maven and Java 20 must be installed. On macOS, select Java 20 and check Maven's Java version:

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 20)
mvn -version
```

### Harness tests

Run the harness tests without Docker or application services. The two real-service checks are skipped:

```sh
mvn -f Backend/tests/pom.xml clean verify
```

### Full-service checks

Start Docker Desktop, then run:

```sh
mvn -f Backend/tests/pom.xml clean verify -Dharness.services=true
```

This runs the harness tests, clean-builds all six services from current source, and then runs the real-service checks. A failed service build stops execution before service checks start. Services and test containers are started and cleaned up by the harness; manual packaging and service startup are unnecessary.

### Reports and cleanup

Results are written under `Backend/tests/target/`:

| Folder | Contents |
| --- | --- |
| `surefire-reports/` | Harness test results. |
| `failsafe-reports/` | Real-service check results, including skipped checks. |
| `harness-logs/` | Service logs from real-service checks. |

The `clean` in the commands above deletes previous harness output before each run. To delete generated harness output without running tests:

```sh
mvn -f Backend/tests/pom.xml clean
```
