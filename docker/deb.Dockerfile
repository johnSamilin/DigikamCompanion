# syntax=docker/dockerfile:1
ARG UBUNTU_VERSION=22.04
FROM ubuntu:22.04 AS tar-compat

FROM ubuntu:${UBUNTU_VERSION} AS build
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
    ca-certificates openjdk-17-jdk fakeroot binutils \
    libfontconfig1 libfreetype6 libgl1 libgtk-3-0 libx11-6 libxi6 libxrender1 libxtst6 \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /workspace
COPY build.gradle.kts settings.gradle.kts gradle.properties gradlew ./
COPY gradle/ gradle/
COPY composeApp/build.gradle.kts composeApp/
COPY composeApp/src/ composeApp/src/
ARG DEB_RELEASE=1
# Ubuntu 26.04 tar fails on nested paths under amd64 emulation (LP #2166326).
RUN --mount=type=cache,target=/root/.gradle,sharing=locked \
    --mount=type=bind,from=tar-compat,source=/usr/bin/tar,target=/usr/local/bin/tar \
    ./gradlew --no-daemon --no-watch-fs -PdesktopOnly -PdebRelease="$DEB_RELEASE" -Pcompose.desktop.verbose=true \
        :composeApp:desktopTest :composeApp:packageDeb || \
    { find composeApp/build/compose/logs/packageDeb -type f -exec cat {} +; exit 1; }

FROM ubuntu:${UBUNTU_VERSION} AS smoke
WORKDIR /artifact
COPY --from=build /workspace/composeApp/build/compose/binaries/main/deb/*_amd64.deb ./
RUN set -eu; \
    set -- ./*_amd64.deb; \
    test "$#" -eq 1; \
    test "$(dpkg-deb -f "$1" Architecture)" = amd64; \
    mkdir -p /usr/share/applications /usr/share/desktop-directories /etc/xdg/menus; \
    apt-get update -qq; \
    DEBIAN_FRONTEND=noninteractive apt-get install -y -q --no-install-recommends \
        fonts-dejavu-core xauth xdotool xvfb "$1"; \
    timeout 45s xvfb-run -a sh -ec ' \
        /opt/ninexfifteen/bin/9x15 & app=$!; \
        trap "kill $app 2>/dev/null || true" EXIT; \
        xdotool search --sync --onlyvisible --name "^9x15$" >/dev/null; \
        kill -0 "$app" \
    '

FROM scratch AS artifact
COPY --from=smoke /artifact/ /
