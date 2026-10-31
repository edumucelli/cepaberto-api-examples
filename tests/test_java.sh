#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -q -f api/v3/pom.xml package dependency:copy-dependencies
classpath='api/v3/target/classes:api/v3/target/dependency/*'
javac -encoding UTF-8 -cp "$classpath" -d api/v3/target/test-classes tests/java/ApiTest.java
java -cp "$classpath:api/v3/target/test-classes" cepaberto.ApiTest
