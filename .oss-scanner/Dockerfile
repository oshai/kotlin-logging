# OSS Scanner build for kotlin-logging (https://github.com/oshai/kotlin-logging).
#
# Uses Debian Bookworm for native OpenJDK 17 (matching CI) and Chromium (needed by Karma for
# jsBrowserTest and wasmJsBrowserTest), plus Android command-line tools for the androidTarget.
# Network access is available during this build and removed afterwards.
FROM debian:bookworm

ENV DEBIAN_FRONTEND=noninteractive \
    LANG=C.UTF-8 \
    LC_ALL=C.UTF-8 \
    JAVA_HOME=/opt/java/openjdk \
    ANDROID_HOME=/opt/android-sdk \
    GRADLE_USER_HOME=/root/.gradle \
    KONAN_DATA_DIR=/root/.konan \
    CHROME_BIN=/usr/local/bin/chromium-no-sandbox

RUN apt-get update && apt-get install -y --no-install-recommends \
      ca-certificates curl git unzip openjdk-17-jdk-headless chromium \
    && rm -rf /var/lib/apt/lists/* \
    && mkdir -p /opt/java \
    && ln -s "/usr/lib/jvm/java-17-openjdk-$(dpkg --print-architecture)" "${JAVA_HOME}" \
    && printf '#!/bin/sh\nexec /usr/bin/chromium --no-sandbox --disable-dev-shm-usage --disable-gpu "$@"\n' \
       > /usr/local/bin/chromium-no-sandbox \
    && chmod 0755 /usr/local/bin/chromium-no-sandbox

ARG ANDROID_TOOLS=14742923
ARG ANDROID_TOOLS_HASH=04453066b540409d975c676d781da1477479dde3761310f1a7eb92a1dfb15af7
ENV PATH="${JAVA_HOME}/bin:${ANDROID_HOME}/cmdline-tools/latest/bin:${PATH}"

RUN curl --proto '=https' --tlsv1.2 -fsSL -o /tmp/tools.zip \
      "https://dl.google.com/android/repository/commandlinetools-linux-${ANDROID_TOOLS}_latest.zip" \
    && echo "${ANDROID_TOOLS_HASH}  /tmp/tools.zip" | sha256sum -c - \
    && mkdir -p "${ANDROID_HOME}/cmdline-tools" \
    && unzip -q /tmp/tools.zip -d "${ANDROID_HOME}/cmdline-tools" \
    && mv "${ANDROID_HOME}/cmdline-tools/cmdline-tools" "${ANDROID_HOME}/cmdline-tools/latest" \
    && rm -f /tmp/tools.zip \
    && (yes || true) | sdkmanager --licenses > /dev/null \
    && sdkmanager "platforms;android-31" > /dev/null

# scanner contract: the checkout lives inside the image, at /src
COPY . /src
WORKDIR /src

# Download the Gradle wrapper and all dependencies (JVM, Android, Kotlin/Native, Node/Yarn),
# compile all Linux-host targets, and run tests while network access is available.
RUN ./gradlew --no-daemon --console=plain build

# Force offline mode for all subsequent Gradle runs; the audit runs without network access.
RUN mkdir -p "${GRADLE_USER_HOME}/init.d" \
    && printf 'gradle.startParameter.offline = true\n' > "${GRADLE_USER_HOME}/init.d/offline.gradle"
