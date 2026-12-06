# BondPrecision: reproducible build and run.
# Base images are pinned by immutable digest; the tags are kept for readability.
# Stage 1 resolves the pinned Maven dependencies, compiles for Java 21 and runs the FULL test
# suite. Any failing invariant test fails the image build.
FROM maven:3.9.9-eclipse-temurin-21@sha256:3a4ab3276a087bf276f79cae96b1af04f53731bec53fb2e651aca79e4b10211e AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
COPY tests ./tests
COPY data ./data
# A single `package` downloads only what the build needs. A separate `dependency:go-offline`
# layer was measured at 66 s on a cold cache because it also fetches unused plugin trees.
RUN mvn -B package

# Stage 2: minimal JRE runtime, no build tools, runs as a non-root user.
FROM eclipse-temurin:21-jre@sha256:6685f53f44eb3e4878625c6995e05384066e9d400df2eb18fcc7888740492ec7
WORKDIR /app
RUN useradd --system --uid 10001 bond && mkdir -p /app/out && chown bond /app/out
COPY --from=build /app/target/bondprecision.jar /app/bondprecision.jar
COPY --from=build /app/data /app/data
COPY scripts/run-all.sh /app/run-all.sh
USER bond
# Default: price the sample data end to end, demonstrate typed rejection of adversarial inputs,
# then run a small reproducible benchmark. Arguments, if given, go straight to the CLI.
ENTRYPOINT ["sh", "/app/run-all.sh"]
