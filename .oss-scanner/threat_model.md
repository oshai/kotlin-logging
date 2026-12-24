# Threat model

## What this project does and where untrusted input enters

`kotlin-logging` is a Kotlin Multiplatform logging facade, not a logging engine like Logback or Log4j 2. On JVM and Android it delegates to SLF4J by default (and optionally to Logback, `java.util.logging`, `android.util.Log`, or a minimal direct console appender). On JS, WasmJS, WasmWasi, and Linux/MinGW/Android Native it writes via the direct appender to the platform console or stdout/stderr. On Darwin (macOS, iOS, watchOS, tvOS) it delegates to Apple's `os_log` through a small cinterop helper.

The library performs no network I/O, no file I/O, no configuration-file parsing, and no deserialization. All runtime backend dependencies (`slf4j-api`, `logback-classic`, `kotlinx-coroutines-slf4j`, `nativeimage`) are `compileOnly`; Log4j 2, Jackson, Logstash Logback Encoder, JUnit, and Mockito are test-only.

Untrusted input enters only through application calls into the facade:

- Log messages, templates, and arguments: `KLoggingEventBuilder.message`, `KLoggingEventBuilder.arguments`, lazy message lambdas `() -> Any?` (and exceptions thrown while evaluating them, caught by `toStringSafe()` unless `-Dkotlin-logging.throwOnMessageError` is set on JVM), and `entry(...)` / `exit(...)` arguments.
- Structured metadata and exceptions: `Marker` names (`KMarkerFactory.getMarker`), `KLoggingEventBuilder.payload` keys and values, `Throwable` causes and messages, and explicit logger names passed to `KotlinLogging.logger(name)`.
- MDC keys and values (JVM): `withLoggingContext` and `withLoggingContextAsync`, plus `LogbackLogEvent` accessors when using the direct Logback backend. Cross-thread, post-exception, or cross-coroutine-suspension leakage of MDC state in multi-tenant servers is in scope.
- Native and cinterop boundaries: `fprintf` in `src/nativeMain/.../ConsoleOutputAppender.kt`, and `os_log_create` / `os_log_with_type` in `src/darwinMain/` (including `cinterop/oslog.def`).

Trusted inputs: JVM system properties (`kotlin-logging-to-jul`, `kotlin-logging-to-logback`, `kotlin-logging-to-direct`, `kotlin-logging-to-android-native`, `kotlin-logging.logStartupMessage`, `kotlin-logging.throwOnMessageError`), the `KOTLIN_LOGGING_STARTUP_MESSAGE` environment variable, mutations to `KotlinLoggingConfiguration`, custom `Appender` / `Formatter` / `KLoggerFactory` implementations, the configured backend and its configuration files, and the application's own code.

## Components that matter most / least

- Highest priority:
  - `src/javaMain/kotlin/io/github/oshai/kotlinlogging/slf4j/internal/` (`LocationAwareKLogger`, `LocationIgnorantKLogger`), especially SLF4J message/argument forwarding and `entry`/`exit` formatting.
  - `src/jvmMain/kotlin/io/github/oshai/kotlinlogging/KotlinLoggingMDC.kt` and `src/jvmMain/kotlin/io/github/oshai/kotlinlogging/coroutines/KotlinLoggingAsyncMDC.kt`.
  - `src/jvmMain/kotlin/io/github/oshai/kotlinlogging/logback/internal/` (`LogbackLoggerWrapper`, `LogbackLogEvent`).
  - `src/commonMain/kotlin/io/github/oshai/kotlinlogging/Formatter.kt` (`DefaultMessageFormatter`) and `internal/MessageInvoker.kt`.
  - `src/nativeMain/kotlin/io/github/oshai/kotlinlogging/ConsoleOutputAppender.kt` and `src/darwinMain/` (including `cinterop/oslog.def`, reviewed statically because Darwin targets cannot be compiled on Linux).
- Lower priority (still in scope):
  - `src/jvmMain/kotlin/io/github/oshai/kotlinlogging/jul/internal/`, `src/androidMain/`, `src/jsMain/`, `src/wasmJsMain/`, `src/wasmWasiMain/`, `KLoggerNameResolver` implementations, and `Target_io_github_oshai_kotlinlogging_KotlinLoggingConfiguration.kt`.
  - `.github/workflows/`, only where untrusted input (pull requests from forks, issues, or comments) can reach a write-scoped `GITHUB_TOKEN` or release secrets.
- Out of scope:
  - Test source sets (`src/*Test/`), `docs/`, `misc/`, `api/`, `build/`, and vulnerabilities inside third-party logging backends or build/test dependencies (`slf4j`, `logback`, `log4j`, `jackson`, `kotlinx-coroutines`, `android.util.Log`, `os_log`).

## How to exercise it

The container builds with OpenJDK 17, Android SDK (`platforms;android-31`), Chromium (for Karma browser tests via `CHROME_BIN`), Kotlin/Native, and Node/Yarn already cached, and installs `/root/.gradle/init.d/offline.gradle` so Gradle always runs offline.

- Run JVM and Logback tests: `./gradlew --no-daemon jvmTest logbackTest`
- Run a single JVM test class: `./gradlew --no-daemon jvmTest --tests 'io.github.oshai.kotlinlogging.KotlinLoggingTest'`
- Run Android unit tests: `./gradlew --no-daemon testDebugUnitTest testReleaseUnitTest`
- Run JS, Wasm, and Linux Native tests: `./gradlew --no-daemon jsNodeTest jsBrowserTest wasmJsBrowserTest wasmWasiNodeTest linuxX64Test`
- Run the full Linux verification suite (including `apiCheck`, `spotlessCheck`, and `lint`): `./gradlew --no-daemon build`
- Add `--rerun` immediately after an individual task name to force re-execution when inputs have not changed.
- Minimal reproducers can be added as JUnit 5 tests under `src/jvmTest/kotlin/` (or `src/jvmLogbackTest/kotlin/` for direct Logback).
- Note: Darwin targets (`macos*`, `ios*`, `watchos*`, `tvos*`) require `<os/log.h>` and are skipped on Linux (`kotlin.native.ignoreDisabledTargets=true`); `mingwX64` is cross-compiled and linked but `mingwX64Test` is skipped on Linux.

## How you rate severity

- Critical: remote code execution, memory corruption, or a format-string vulnerability in `kotlin-logging` (for example in Kotlin/Native or `oslog.def` cinterop), or a CI/release workflow flaw that lets an unprivileged actor steal publishing secrets or tamper with released artifacts.
- High: cross-request or cross-tenant data leakage introduced by `kotlin-logging` (for example `withLoggingContext` or `withLoggingContextAsync` leaking MDC state across threads or coroutine suspensions, or `LogbackLogEvent` exposing another thread's MDC/context during deferred/async logging), double-formatting or template-injection bugs introduced by `kotlin-logging` itself where untrusted input is re-interpreted as format placeholders or lookups, or an unconditional crash, hang, infinite recursion, or unbounded allocation triggered purely by untrusted log inputs.
- Medium: unexpected exception escaping `toStringSafe()` when `kotlin-logging.throwOnMessageError` is unset, or memory/resource exhaustion tied to wrapper-managed state (for example unbounded allocations or non-terminating traversal on malformed/cyclic `Throwable` chains).
- Low: defense-in-depth hardening without a demonstrated exploit path, or disclosure limited to non-sensitive internal metadata.

## Anything to leave alone

- Log injection (forged newlines/CRLF, ANSI escape sequences, or log spoofing): like SLF4J itself, `kotlin-logging` intentionally passes message strings through verbatim. Sanitization is the responsibility of the application or logging backend encoder.
- Missing secrets redaction or logging of sensitive data passed by the caller, including `src/darwinMain/cinterop/oslog.def` using `%{public}s` (intentional so pre-formatted messages are not replaced with `<private>` by Apple Unified Logging; report only distinct bugs such as format-string injection).
- Vulnerabilities, JNDI/lookup behavior, or misconfigurations in the underlying logging engine (SLF4J, Logback, Log4j 2, JUL, `android.util.Log`, `os_log`) that occur without `kotlin-logging` altering or misusing the API contract.
- Unbounded memory use simply from an application logging an already-huge string, or unbounded logger creation when the application passes attacker-controlled strings directly to `KotlinLogging.logger(name)` (delegated directly to the backend factory's registry).
- Misbehaving caller lambdas or `toString()` implementations (blocking, infinite loops, `OutOfMemoryError`, `StackOverflowError`, or throwing when `kotlin-logging.throwOnMessageError` is explicitly enabled).
- Known non-security functional limitations: `payload` being ignored by backends without structured key-value support (Direct, Darwin, Android, JUL), `KLoggerNameResolver` naming accuracy on minified JS or inner classes, and the startup banner controlled by `logStartupMessage`.
- Intentional dependency version pins documented in `gradle/libs.versions.toml` and `.github/dependabot.yml` (Kotlin 2.1.x, `kotlinx-coroutines` < 1.11.0, Gradle 8.x, and AGP 8.x for Kotlin 2.0 consumer compatibility), and the fact that Darwin targets cannot compile on Linux.
- `dokkaJar` requiring network access for external doc links.
