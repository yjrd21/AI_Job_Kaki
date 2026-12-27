#!/bin/sh
# All service test suites, including context-load tests. Dependencies must be running.
set -eu

test_backend=$(cd "${1:?Backend directory is required}" && pwd)
test_maven=${2:-mvn}
test_config="$test_backend/tests/environment/service-tests.properties"

# Continue through the suites so one failure does not hide another service's results.
test_status=0
for service in configserver eureka userservice jobservice aiservice gateway; do
    printf 'Testing service: %s\n' "$service"
    test_eureka=false
    if [ "$service" = eureka ]; then
        test_eureka=true
    fi
    if ! "$test_maven" --batch-mode --no-transfer-progress \
        -f "$test_backend/$service/pom.xml" clean verify \
        "-Dspring.config.location=file:$test_config" \
        "-Dharness.service=$service" "-Deureka.client.enabled=$test_eureka"; then
        test_status=1
    fi
done
exit "$test_status"
