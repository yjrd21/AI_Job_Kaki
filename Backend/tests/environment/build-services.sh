#!/bin/sh
# Run by the harness before integration tests. Any failed build stops this script.
set -eu

build_backend=$(cd "${1:?Backend directory is required}" && pwd)
build_maven=${2:?Maven executable is required}

for service in configserver eureka userservice jobservice aiservice gateway; do
    printf 'Building service from current source: %s\n' "$service"
    "$build_maven" --batch-mode --no-transfer-progress --fail-fast \
        -f "$build_backend/$service/pom.xml" -Dmaven.test.skip=true clean package
done
