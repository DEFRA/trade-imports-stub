# Design notes

## Build

- `spring-boot-devtools` gives hot reload in the workspace's docker-compose dev stack (the `dev-run` stage). It is `optional`, so it never reaches a project that depends on this one, and Spring Boot's `repackage` leaves it out of the production jar.
- Surefire and Failsafe both run tests with `@{argLine} -javaagent:${org.mockito:mockito-core:jar}`. The `@{argLine}` late-binds JaCoCo's `-javaagent`, which `prepare-agent` sets after the plugin configuration is read. The `dependency-paths` execution of `dependency:properties` sets the Mockito jar's path, so Mockito loads as an agent at start-up instead of attaching itself, which a future JDK will refuse. JaCoCo writes its report on `verify`.

### Toolchain

- The Maven wrapper (`mvnw`, `.mvn/wrapper/maven-wrapper.properties`) is the Maven every build runs: CI, the Dockerfile and `docker/dev-run.sh`. `distributionSha256Sum` is the SHA-256 of the Maven zip `distributionUrl` names, so the wrapper refuses a download that differs. Dependabot's `maven` ecosystem reads only `pom.xml`, so nothing moves the wrapper yet: a Maven upgrade changes `distributionUrl` and `distributionSha256Sum` together, by hand, with `./mvnw wrapper:wrapper -Dmaven=<version> -Dtype=only-script` and the new checksum. The `build-tools` Enforcer execution refuses a Maven older than 3.9.0 and a JDK older than `<java.version>`.
- The Java major is written in three places that cannot read each other: `.java-version`, which CI's `setup-java` and local version managers read; `<java.version>` in `pom.xml`, which Spring Boot turns into the compiler's `release`; and the `amazoncorretto` tag in the Dockerfile, because the CDP build action passes no build arguments. `JavaVersionPinsTest` fails when they name different majors.
- Every Dockerfile stage starts `FROM corretto`, a stage named once from a full `amazoncorretto` tag such as `25.0.5-alpine3.24`. Dependabot's `docker` ecosystem reads only a `FROM` line with a literal tag, so the tag cannot sit in an `ARG`.

### Dependencies

- The service runs on Spring Boot 4.1, which brings Jackson 3 (`tools.jackson`), Tomcat 11 and Testcontainers 2 at the versions it manages. The pom overrides none of them.
- Jackson 2 (`com.fasterxml.jackson`) is still on the classpath, through `aws-embedded-metrics` and springdoc. Jackson 3 ignores Jackson 2's `@JsonNaming` and other databind annotations, so an old import compiles and silently changes a reply's field names. The `noJackson2DataBinding` Checkstyle rule refuses imports from `com.fasterxml.jackson.databind` and `com.fasterxml.jackson.core`. `com.fasterxml.jackson.annotation` is the package Jackson 3 reads too, so it stays allowed.
- `spring.jackson.use-jackson2-defaults` keeps Jackson 2's reading and writing defaults: a missing primitive reads as its default rather than refusing the body, and properties keep their declared order. It turns off `detect-parameter-names`, which Spring Boot otherwise sets, so `application.yml` turns it back on.
- The `dependency-convergence` Enforcer execution fails the build when one Jackson library, 2 or 3, resolves at two versions.
- `lombok.version` and `maven-dependency-plugin.version` are the version properties the pom sets. `maven-dependency-plugin.version` is newer than the release Spring Boot manages.
- Mongo's connection settings live under `spring.mongodb`, where Spring Boot reads them, and `auto-index-creation` under `spring.data.mongodb`, where Spring Data reads it. `MongoConfig` reads the connection pool, read preference and write concern from `spring.mongodb` too. `management.health.mongodb.enabled: false` keeps Mongo out of `/health`, so the CDP and Dockerfile health checks pass while Mongo is unreachable.
- Publish submits the resolved Maven tree to GitHub's dependency graph, so Dependabot alerts cover transitive dependencies.

### Test container images

- Each image an integration test starts is named once, in `src/test/resources/containers/<name>.Dockerfile`, a single `FROM` line Dependabot's `docker` ecosystem moves. Tests read it with `ContainerImages.named("<name>")`, and the `containerImageFromDockerfile` Checkstyle rules refuse an image written in Java: a string passed to a container's constructor, `DockerImageName.parse` or `RemoteDockerImage`, and any string shaped like `owner/name:tag`, `owner/name@sha256:…` or `name:latest`, wherever it is. A bare official image such as `"mongo:7.0"` is not caught by shape, because `host:port` strings look the same. `ContainerImagesTest` fails on a missing tag, on `latest`, and on a tag that is only a major or a major and minor, such as `7.0`, because the image behind it changes with each patch release.
- Mongo runs the release the workspace stack's `mongo:7.0` pointed at when it was pinned. Squid runs the release `latest` pointed at when it was pinned, `6.6-24.04_beta`, where `_beta` is Ubuntu's release channel, not a Squid beta.

## Default profile test

- `DefaultProfileIT` boots the service with no Spring profile, configured only through the variables CDP sets (`MONGO_URI`, `TRUSTSTORE_CDP_ROOT_CA`, `ENVIRONMENT`; the service's cdp-app-config file sets none of its own), so `application.yml` is what it reads, as on CDP. Every other integration test runs on the `integration-test` profile, which turns Mongo TLS off.
- Its Mongo requires TLS, with a certificate for `localhost` that `LocalhostTlsCertificate` makes with the JDK's `keytool` at test time, so no private key is kept in the repo. The certificate reaches the service as `TRUSTSTORE_CDP_ROOT_CA`, Base64-encoded PEM, as CDP passes its root certificate, so a Mongo client that stopped trusting `TrustStoreConfiguration`'s context fails the test.
- It sets `logging.config` to `logback-integration-test.xml`, as the `integration-test` profile does. Spring Boot configures Logback once for the whole test JVM, so a context on another logging configuration changes the console format the other integration tests read.
- It sets `AWS_EMF_ENVIRONMENT` to `Local`, because the EMF library resolves its environment once per JVM and keeps it, and `STS_SIMULATOR_PORT` to `0`, so the STS simulator's second connector takes a free port rather than 8098, which a running workspace stack holds.

## Logging

- Every line is written by `EcsEventEncoder`, which nests the dotted ECS keys (`event.dataset`, `log.logger`, `process.thread.name`, the MDC's `trace.id`, `http.*` and `url.*`) into objects. CDP's log pipeline drops those fields from a line that writes them flat, as Elastic's own `EcsEncoder` does.
- The tests write every line they log to `target/ecs-logs`: unit tests through `logback-test.xml` to `unit.log`, integration tests through `logback-integration-test.xml`, which `application-integration-test.yml` names, to `integration.log`. The `Run Pull Request Checks` job, the one the main ruleset requires, then runs `.github/scripts` over both files and fails when CDP's pipeline would drop a field from a line or reject it.
