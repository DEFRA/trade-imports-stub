# Design notes

## Build

- `spring-boot-devtools` gives hot reload in the workspace's docker-compose dev stack (the `dev-run` stage). It is `optional`, so it never reaches a project that depends on this one, and Spring Boot's `repackage` leaves it out of the production jar.
- Surefire and Failsafe both run tests with `@{argLine} -javaagent:${org.mockito:mockito-core:jar}`. The `@{argLine}` late-binds JaCoCo's `-javaagent`, which `prepare-agent` sets after the plugin configuration is read. The `dependency-paths` execution of `dependency:properties` sets the Mockito jar's path, so Mockito loads as an agent at start-up instead of attaching itself, which a future JDK will refuse. JaCoCo writes its report on `verify`.

### Toolchain

- The Maven wrapper (`mvnw`, `.mvn/wrapper/maven-wrapper.properties`) is the Maven every build runs: CI, the Dockerfile and `docker/dev-run.sh`. `distributionSha256Sum` is the SHA-256 of the Maven zip `distributionUrl` names, so the wrapper refuses a download that differs. Dependabot's `maven` ecosystem reads only `pom.xml`, so nothing moves the wrapper yet: a Maven upgrade changes `distributionUrl` and `distributionSha256Sum` together, by hand, with `./mvnw wrapper:wrapper -Dmaven=<version> -Dtype=only-script` and the new checksum. The `build-tools` Enforcer execution refuses a Maven older than 3.9.0 and a JDK older than `<java.version>`.
- The Java major is written in three places that cannot read each other: `.java-version`, which CI's `setup-java` and local version managers read; `<java.version>` in `pom.xml`, which Spring Boot turns into the compiler's `release`; and the `amazoncorretto` tag in the Dockerfile, because the CDP build action passes no build arguments. `JavaVersionPinsTest` fails when they name different majors.
- Every Dockerfile stage starts `FROM corretto`, a stage named once from a full `amazoncorretto` tag such as `25.0.5-alpine3.24`. Dependabot's `docker` ecosystem reads only a `FROM` line with a literal tag, so the tag cannot sit in an `ARG`.

### Dependencies

- `dependency:analyze-only` (execution `declared-dependencies`) runs before the tests and fails the build on a declared dependency nothing uses, or a used one the pom does not declare. A starter is an empty jar that only brings other libraries in, so the check always reports it unused: each starter the service runs on is listed by name in the ignore list, with springdoc's starter and devtools, which bring code in at run time. A starter added to the pom fails the build until it is listed too. The libraries those starters bring are ignored when used undeclared. A new library goes in the pom, and only goes in an ignore list when the same holds for it. The check skips when `maven.test.skip` is set, because test-scope dependencies would then look unused.
- `jackson-datatype-jsr310` comes from Spring Boot's Jackson, through `spring-boot-starter-json` and `aws-embedded-metrics`, so every Jackson module runs one release.
- No Spring Cloud and no BouncyCastle is on the classpath. The `dependency-convergence` Enforcer execution fails the build when one library resolves at two versions in the httpcomponents, AWS SDK, Spring Cloud, Jackson or BouncyCastle families. It also bans `bcprov-jdk18on` older than 1.87, which GHSA-9pwp-9qqc-pr26 and GHSA-qp49-qgx5-5m26 affect, and `bcprov-jdk15on`, so a library that brings one in fails the build.
- Each version family takes its version from one property: `testcontainers.version` and `lombok.version`.
- Publish submits the resolved Maven tree to GitHub's dependency graph, so Dependabot alerts cover transitive dependencies. Each pull request submits its own tree and runs dependency review, which fails on a critical advisory in a dependency the pull request adds or moves. Dependabot pull requests run it too: the job's `permissions` raise their token to `contents: write`. A fork's pull request gets a read-only token whatever the workflow asks for, so it skips the review.
- Dependency review sees only what a pull request changes, so an advisory published against a dependency already on `main` does not reach it. The `Critical Advisories` workflow fails on every push to `main`, and each morning, while the repo has an open critical Dependabot alert.
- OSS Index and OWASP dependency-check are not used: OSS Index refuses requests without an account, and dependency-check needs an NVD API key. Both would need a repo secret. Dependency review and Dependabot alerts read GitHub's advisory database with the workflow's own token.

### Test container images

- Each image an integration test starts is named once, in `src/test/resources/containers/<name>.Dockerfile`, a single `FROM` line Dependabot's `docker` ecosystem moves. Tests read it with `ContainerImages.named("<name>")`, and the `containerImageFromDockerfile` Checkstyle rules refuse an image written in Java: a string passed to a container's constructor, `DockerImageName.parse` or `RemoteDockerImage`, and any string shaped like `owner/name:tag`, `owner/name@sha256:…` or `name:latest`, wherever it is. A bare official image such as `"mongo:7.0"` is not caught by shape, because `host:port` strings look the same. `ContainerImagesTest` fails on a missing tag, on `latest`, and on a tag that is only a major or a major and minor, such as `7.0`, because the image behind it changes with each patch release.
- Mongo runs the release the workspace stack's `mongo:7.0` pointed at when it was pinned. Squid runs the release `latest` pointed at when it was pinned, `6.6-24.04_beta`, where `_beta` is Ubuntu's release channel, not a Squid beta.

## Logging

- Every line is written by `EcsEventEncoder`, which nests the dotted ECS keys (`event.dataset`, `log.logger`, `process.thread.name`, the MDC's `trace.id`, `http.*` and `url.*`) into objects. CDP's log pipeline drops those fields from a line that writes them flat, as Elastic's own `EcsEncoder` does.
- The tests write every line they log to `target/ecs-logs`: unit tests through `logback-test.xml` to `unit.log`, integration tests through `logback-integration-test.xml`, which `application-integration-test.yml` names, to `integration.log`. The `Run Pull Request Checks` job, the one the main ruleset requires, then runs `.github/scripts` over both files and fails when CDP's pipeline would drop a field from a line or reject it.

## Outbound proxy

- `ProxyConfig` reads `HTTP_PROXY` (`cdp.proxyUrl`) once and gives each HTTP client builder a `ProxySelector` to set on itself. It sets no JVM proxy property and no default `ProxySelector`, so only the clients built from it go through the proxy. A value that is not `http://host:port` fails startup.
- `OutboundThroughCdpProxyIT` starts a Squid proxy, sends an HTTPS call through the `RestClient` bean to a host that does not exist and asserts Squid logged a `CONNECT` to it on port 443. The call itself fails: the test proves the route CDP takes, not a response.
