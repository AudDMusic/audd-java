# AGENTS.md

This repository is the official Java SDK for the AudD music recognition API, published on Maven Central as `io.audd:audd` (module `io.audd`, Java 11+). It wraps the HTTP API (`https://api.audd.io/`, `https://enterprise.audd.io/`): recognition, enterprise recognition of long files, streams and longpoll, custom catalog uploads.

## Layout

- `src/main/java/io/audd/AudD.java`, `AsyncAudD.java`: the blocking and `CompletableFuture` clients
- `AudDOptions.java`, `RecognizeOptions.java`, `EnterpriseOptions.java`: client and per-call options (builders)
- `models/`: response models; `errors/`: `AudDException` and its `AudD*Error` subclasses, `ErrorMapping.java`
- `streams/`, `customcatalog/`, `advanced/`: streams, stored plays and airplay reports (`StreamHistory.java`), longpoll; custom catalog; the `advanced` namespace
- `internal/`: transport (OkHttp), JSON mapping (`Json.java`, `ResponseDecoder.java`), retries (`RetryClass.java`, `RetryPolicy.java`), `UserAgent.java` (`SDK_VERSION`)
- `src/main/java/module-info.java`: the JPMS module
- `src/test/java/io/audd/`: JUnit 5 tests; HTTP goes to OkHttp's `MockWebServer`
- `src/test/java/io/audd/contract/`: response parsing checked against fixtures from AudDMusic/audd-openapi
- `examples/`: runnable programs

## Commands

What CI runs (`.github/workflows/ci.yml`, JDK 11, 17 and 21):

```sh
mvn -B verify
```

On JDK 21, CI also checks the module descriptor of the built jar:

```sh
jar --describe-module --file=target/audd-<version>.jar
```

Contract tests (`.github/workflows/contract.yml`) need a checkout of https://github.com/AudDMusic/audd-openapi; without `AUDD_OPENAPI_FIXTURES` they are disabled:

```sh
AUDD_OPENAPI_FIXTURES=../audd-openapi/fixtures mvn -B test -Dtest='*ContractTest' -DfailIfNoTests=false
```

## Tests and the live API

- Tests must not call the live API. Use `MockWebServer`, as `ClientBehaviourTest` does.
- Never put a real API token in code, tests, fixtures or docs. Use `your-api-token`.

## Conventions a change must keep

- A successful response never fails to parse because a field is missing, has an unexpected type, or is a key the SDK doesn't model: values degrade to `null` and the rest of the result survives. Exceptions come only from `status: error` responses, undecodable JSON, transport failures and invalid caller input. `models/EnterpriseLenientParseTest.java` covers this; extend it when you add a field.
- `recognize()` returns `null` when the request succeeded and no song matched. That is not an error.
- Class names use `AudD` casing (`AudD`, `AsyncAudD`, `AudDException`, `AudDApiError`, `AudDEvent`), never `Audd`.
- The code compiles for Java 11 (`maven-compiler-plugin` source and target 11) and keeps `module-info.java` valid.
- Models keep `extras()` for server fields outside the typed surface; `RecognizeOptions`, `EnterpriseOptions` and the options in `streams/` take `extraParameters`.
- Retries are cost-aware (README, Configuration): recognition retries on 5xx and on connection failures before the upload, and `customcatalog` `add` is never retried automatically.
- README.md is the full reference. Update it when the public API changes.
- The version is in `pom.xml` and `internal/UserAgent.java`. Pushing a `v*` tag runs `.github/workflows/release.yml`, which publishes to Maven Central. Don't tag or publish unless asked.

## Using this SDK in another project

```xml
<dependency>
  <groupId>io.audd</groupId>
  <artifactId>audd</artifactId>
  <version>1.5.21</version>
</dependency>
```

From the README:

```java
import io.audd.AudD;

try (AudD audd = new AudD("your-api-token")) {
    var result = audd.recognize("https://audd.tech/example.mp3");
    if (result != null) {
        System.out.println(result.artist() + " — " + result.title());
    }
}
```

- `AudD.fromEnvironment()` reads the token from `AUDD_API_TOKEN`. Get a token at https://dashboard.audd.io.
- For long files (full songs, videos, broadcasts, DJ sets) use the enterprise endpoint. It counts one request per 12 seconds of audio, so always set `limit` while developing:

  ```java
  var matches = audd.recognizeEnterprise(
      Path.of("broadcast.mp3"),
      EnterpriseOptions.builder().limit(1).build());
  ```

- Full docs: https://docs.audd.io/sdks/java (markdown: https://docs.audd.io/sdks/java.md). Guide for agents adding AudD to a project: https://docs.audd.io/AGENTS.md
