#!/usr/bin/env bash
# Compiles and runs the core checks without Android tooling (uses the Kotlin compiler bundled with Gradle).
set -e
cd "$(dirname "$0")/.."
L=${GRADLE_LIB:-/opt/gradle/lib}
CP="$L/kotlin-compiler-embeddable-2.0.21.jar:$L/kotlin-stdlib-2.0.21.jar:$L/kotlin-script-runtime-2.0.21.jar:$L/kotlin-reflect-2.0.21.jar:$L/kotlin-daemon-embeddable-2.0.21.jar:$L/trove4j-1.0.20200330.jar:$L/annotations-24.0.1.jar:$L/kotlinx-coroutines-core-jvm-1.6.4.jar"
OUT=$(mktemp -d)
java -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -cp "$L/kotlin-stdlib-2.0.21.jar" -d "$OUT" \
  app/src/main/java/org/rothweiler/homeboard/core/*.kt app/src/test/java/org/rothweiler/homeboard/core/CoreChecks.kt
java -cp "$OUT:$L/kotlin-stdlib-2.0.21.jar" org.rothweiler.homeboard.core.CoreChecks
