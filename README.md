# audd-java

[![Powered by AudD](https://img.shields.io/badge/Music_Recognition-AudD_API-2a4eef)](https://audd.io)
[![CI](https://github.com/AudDMusic/audd-java/actions/workflows/ci.yml/badge.svg)](https://github.com/AudDMusic/audd-java/actions/workflows/ci.yml)
[![Contract](https://github.com/AudDMusic/audd-java/actions/workflows/contract.yml/badge.svg)](https://github.com/AudDMusic/audd-java/actions/workflows/contract.yml)
[![Maven Central](https://img.shields.io/maven-central/v/io.audd/audd.svg)](https://central.sonatype.com/artifact/io.audd/audd)

Official Java SDK for [music recognition API](https://audd.io): identify music from a short audio clip, a long audio file, or a live stream.

The API itself is so simple that it can easily be used even without an SDK: [docs.audd.io](https://docs.audd.io).

## Install

Maven:

```xml
<dependency>
  <groupId>io.audd</groupId>
  <artifactId>audd</artifactId>
  <version>1.6.0</version>
</dependency>
```

Get your API token at [dashboard.audd.io](https://dashboard.audd.io). The first 300 requests are free.

Gradle (Kotlin DSL):

```kotlin
implementation("io.audd:audd:1.6.0")
```

Java 11+. Modular consumers: `requires io.audd;`.

## Hello, AudD

Recognize from a URL:

```java
import io.audd.AudD;

try (AudD audd = new AudD("your-api-token")) {
    var result = audd.recognize("https://audd.tech/example.mp3");
    if (result != null) {
        System.out.println(result.artist() + " — " + result.title());
    }
}
```

Recognize a local file:

```java
import io.audd.AudD;
import java.nio.file.Path;

try (AudD audd = new AudD("your-api-token")) {
    var result = audd.recognize(Path.of("clip.mp3"));
    if (result != null) {
        System.out.println(result.artist() + " — " + result.title());
    }
}
```

`recognize(Object)` accepts a URL string, `Path`, `File`, `byte[]`, or
`InputStream`. The public `"test"` token works without an account, for up to
10 requests a day.

## Authentication

Pass the token explicitly:

```java
AudD audd = new AudD("your-token");
// or, with the builder:
AudD audd = AudD.builder().apiToken("your-token").build();
```

Or set `AUDD_API_TOKEN` in the environment and the builder picks it up:

```java
AudD audd = AudD.fromEnvironment();   // reads AUDD_API_TOKEN
```

For long-running services that hot-rotate credentials,
`audd.setApiToken(newToken)` is atomic and thread-safe — in-flight
requests finish on the old token, subsequent ones use the new one.

## What you get back

By default `recognize()` returns the core tags plus AudD's universal song
link — no metadata-block opt-in needed:

```java
import io.audd.AudD;
import io.audd.models.RecognitionResult;
import io.audd.models.StreamingProvider;
import java.nio.file.Path;

try (AudD audd = new AudD("your-token")) {
    RecognitionResult r = audd.recognize(Path.of("clip.mp3"));
    if (r == null) return;   // no match

    // Core metadata
    System.out.println(r.artist() + " — " + r.title());
    System.out.println("album:        " + r.album());
    System.out.println("released:     " + r.releaseDate());
    System.out.println("label:        " + r.label());
    System.out.println("timecode:     " + r.timecode());   // where the clip is in the song, e.g. 00:56
    System.out.println("song_link:    " + r.songLink());   // lis.tn page (links into every provider)

    // Helpers — driven off songLink, work without any returnMetadata opt-in
    System.out.println("thumbnail:    " + r.thumbnailUrl());            // cover art
    System.out.println("on Spotify:   " + r.streamingUrl(StreamingProvider.SPOTIFY));
    r.streamingUrls().forEach((p, url) -> System.out.println(p.slug() + ": " + url));

    // Custom-catalog match? audio_id is set, public-match fields aren't.
    if (r.isCustomMatch()) {
        System.out.println("matched custom audio_id=" + r.audioId());
    }
}
```

If you need provider-specific metadata blocks, opt in per call. Request
only what you need — each provider you ask for adds latency:

```java
import io.audd.RecognizeOptions;

RecognitionResult r = audd.recognize(
    "https://audd.tech/example.mp3",
    RecognizeOptions.builder()
        .returnMetadata("apple_music", "spotify")
        .build()
);
if (r == null) return;   // no match

if (r.appleMusic() != null) System.out.println("Apple Music: " + r.appleMusic().url());
if (r.spotify()    != null) System.out.println("Spotify uri: " + r.spotify().uri());
System.out.println("preview:     " + r.previewUrl());  // first preview across requested providers, null if none
```

Valid `returnMetadata` values: `apple_music`, `spotify`, `deezer`,
`musicbrainz`. Block accessors (`r.appleMusic()`, etc.) return
`null` when not requested.

For longer audio files, use `audd.recognizeEnterprise(source,
opts)` — it returns `List<EnterpriseMatch>`. Each `EnterpriseMatch`
carries the same core tags plus `score()`, `startSeconds()`, `endSeconds()`,
`startOffset()`, `endOffset()`, `isrc()`, `upc()`. Custom-catalog matches
carry `audioId()` instead of the public-catalog tags, with the same
`isCustomMatch()` / `isPublicMatch()` helpers. `startSeconds()` and
`endSeconds()` are where the song plays in your file, in seconds — precise
because accurate offsets are requested by default (pass
`accurateOffsets(false)` to opt out). If the response doesn't say where the
song ends, `endSeconds()` is `null`. Behind them, `startOffset()` and
`endOffset()` are the raw fragment-relative milliseconds. Access to `isrc`,
`upc`, and `score` requires a Startup plan or higher — [contact
us](mailto:api@audd.io) for enterprise features.

### Reading additional metadata

`RecognitionResult` and the per-provider blocks each expose
`extras()` — a `Map<String, Object>` of every field the server returned
that doesn't have a typed accessor. This is the entry point for
additional fields the SDK doesn't surface as typed properties:

```java
Object isrc = r.spotify().extras().get("external_ids");   // server may add more keys
JsonNode raw = r.rawResponse();                           // full unparsed JSON tree
```

For sending arbitrary form fields the typed parameters don't cover, pass an
`extraParameters` map via `RecognizeOptions` / `EnterpriseOptions`:

```java
RecognitionResult r = audd.recognize(
    Path.of("snippet.wav"),
    RecognizeOptions.builder()
        .returnMetadata("apple_music")
        .extraParameters(Map.of("my_custom_flag", "1"))
        .build()
);
```

Typed parameters win on collision.

## Errors

Every error from a request extends `AudDException`:

```
AudDException
├── AudDApiError                       // server returned status=error
│   ├── AudDAuthenticationError        (900, 901, 903)
│   ├── AudDQuotaError                 (902)
│   ├── AudDSubscriptionError          (904, 905)
│   │   └── AudDCustomCatalogAccessError
│   ├── AudDInvalidRequestError        (50, 51, 600/601/602, 612, 700/701/702, 906)
│   ├── AudDInvalidAudioError          (300, 400, 500)
│   ├── AudDRateLimitError             (611, 613, 614)
│   ├── AudDStreamLimitError           (610)
│   ├── AudDNotReleasedError           (907)
│   ├── AudDBlockedError               (19, 31337)
│   ├── AudDNeedsUpdateError           (20)
│   └── AudDServerError                (100, 1000, generic 5xx)
├── AudDConnectionError                // network / TLS / timeout, no response
└── AudDSerializationError             // 2xx with malformed JSON
```

Catch the leaf you care about, or pattern-match on Java 21:

```java
try {
    audd.recognize(clip);
} catch (AudDException e) {
    switch (e) {
        case AudDQuotaError q          -> backOffUntilNextMonth();
        case AudDRateLimitError r      -> sleepAndRetry();
        case AudDInvalidAudioError ia  -> log.warn("not music: {}", ia.getMessage());
        case AudDConnectionError ce    -> log.warn("network: {}", ce.getMessage());
        default                        -> throw e;
    }
}
```

Every `AudDApiError` exposes `errorCode()`, `httpStatus()`, and
`requestId()` for support tickets. `AsyncAudD` futures fail with the same
exception types, wrapped in the usual `CompletionException` /
`ExecutionException`.

Invalid arguments, such as a file path that doesn't exist or an unsupported
source type, throw `IllegalArgumentException` before anything is sent.

## Configuration

```java
import io.audd.AudD;
import okhttp3.OkHttpClient;

AudD audd = AudD.builder()
    .apiToken("your-token")
    .maxRetries(5)
    .backoffFactorMs(1000)
    .standardTimeoutSeconds(120)
    .enterpriseTimeoutSeconds(7200)
    .httpClient(new OkHttpClient.Builder()      // corporate proxy, custom interceptors
        // .proxy(...)
        .build())
    .onDeprecation(msg -> log.warn("audd-deprecation: {}", msg))
    .onEvent(event -> metrics.record(event))    // request / response / exception
    .build();
```

`maxRetries` is the number of attempts per call, the first one included. A
recognition is tried again when no connection could be made, and after a 5xx
answer: that answer comes after the upload, so each retry sends the audio
again. With `maxRetries(1)`, every call is sent once. After a timeout, or when
the connection breaks after the audio was sent, a recognition isn't sent
again, because the server may already have the audio. Reads, such as
`streams().list()`, are tried again on 408/429/5xx and connection errors, and
changes, such as `streams().add(...)`, only when no connection could be made.

An injected `httpClient` keeps its proxy, interceptors and connection pool;
the SDK sets its read and write timeouts from `standardTimeoutSeconds` and
`enterpriseTimeoutSeconds`. For [past plays](#past-plays-and-airplay-reports)
and the [custom catalog](#custom-catalog-advanced), it waits at least 90 seconds for
data, and for airplay reports 150. For a single call, `timeoutMs(...)` on `RecognizeOptions` / `EnterpriseOptions`
caps each attempt at that many milliseconds.

## Async

`AsyncAudD` mirrors `AudD` and returns `CompletableFuture` from every
network method. Same builder, same configuration:

```java
import io.audd.AsyncAudD;
import io.audd.AudD;

try (AsyncAudD audd = AudD.builder().apiToken("your-token").buildAsync()) {
    audd.recognize("https://audd.tech/example.mp3")
        .thenAccept(r -> {
            if (r != null) System.out.println(r.artist() + " — " + r.title());
        })
        .join();
}
```

## Streams

A stream is a long-running URL (radio, Twitch, YouTube live) that AudD
monitors and reports matches against. AudD also stores them, so you can
[read the plays later](#past-plays-and-airplay-reports). Manage streams via
`audd.streams()`:

```java
import io.audd.streams.AddStreamRequest;

audd.streams().setCallbackUrl("https://your-app.example.com/audd-hook");
audd.streams().add(new AddStreamRequest("https://stream.example.com/live", 1234));
var streams = audd.streams().list();
audd.streams().delete(1234);
```

Match events arrive two ways. Either AudD POSTs each match to your
callback URL — parse the body inside your handler:

```java
import io.audd.errors.AudDSerializationError;
import io.audd.models.CallbackEvent;
import io.audd.streams.Streams;

static void onCallback(byte[] body) {
    try {
        CallbackEvent event = Streams.parseCallback(body);
        event.match()
            .map(m -> m.song())   // null when the recognition carried no songs
            .ifPresent(s -> System.out.println(s.artist() + " — " + s.title()));
        event.notification().ifPresent(n ->
            System.out.println("notification: " + n.notificationMessage()));
    } catch (AudDSerializationError e) {
        System.err.println("not a callback: " + e.getMessage());
    }
}
```

Answer `200 OK` to every POST on the callback path, as the handlers below do,
and log a body you can't read: a callback that gets another status is [put in
a queue and sent again](https://docs.audd.io/streams#using-callbacks).

`parseCallback` is overloaded for `InputStream`, `byte[]`, and Jackson
`JsonNode`. From an `InputStream`, it reads at most 1 MiB, and it throws an
`AudDSerializationError` for a larger body. The returned `CallbackEvent` has exactly one of `match()` /
`notification()` populated. A match is one play of a song: `song()` is the top
match, and `alternatives()` can have other candidates for the same play,
sometimes with a different `artist`/`title`. `song()` is `null` when the
server sends a recognition with an empty `results` list.

#### Per-framework wiring

**Spring Boot** (`@RestController`):

```java
import java.io.IOException;
import java.io.InputStream;
import org.springframework.web.bind.annotation.*;

@RestController
public class AudDCallbackController {
    @PostMapping("/audd/callback")
    public void handle(InputStream body) throws IOException {
        onCallback(body.readAllBytes());
    }
}
```

**Javalin** (7 or later):

```java
import io.javalin.Javalin;

Javalin.create(config ->
    config.routes.post("/audd/callback", ctx -> onCallback(ctx.bodyAsBytes()))
).start(8080);
```

**Servlet API**:

```java
@WebServlet("/audd/callback")
public class AudDCallbackServlet extends HttpServlet {
    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        onCallback(req.getInputStream().readAllBytes());
    }
}
```

### Receiving events without a callback URL (longpoll)

If hosting a callback receiver isn't an option, longpoll for events
directly. Three callback registrations — match, notification, error —
drive a blocking dispatch loop:

```java
import io.audd.streams.LongpollPoll;

long radioId = 1L; // any integer you choose — your handle for this stream
try (LongpollPoll poll = audd.streams().longpoll(radioId)) {
    poll.onMatch(m -> System.out.println(m.song().artist() + " — " + m.song().title()));
    poll.onNotification(n -> System.out.println("notif: " + n.notificationMessage()));
    poll.onError(err -> System.err.println(err));
    poll.run();   // blocks until close() or terminal error
}
```

`runAsync()` returns a `CompletableFuture<Void>` if you'd rather drive the
loop on a daemon thread. `close()` is idempotent and safe to call from
any thread (signal handler, shutdown hook, etc.); it cancels the request
in flight, so the loop ends at once.

Matches and notifications arrive in order, and each request asks only for
events newer than the newest one already received. A match passed to `onMatch`
always has a `song()`. `onError` fires once and ends the loop: when the
server rejects the request (an `AudDInvalidRequestError` with the server's
message, for example for a `timeout` outside 1–120 seconds), when network
failures or HTTP 5xx persist through `maxRetries` attempts, or when your
callback throws. Each request waits up to 50 seconds for events; set
another wait with `LongpollOptions.builder().timeout(seconds)`.

For browser widgets, embedded UIs, or anywhere you need to consume a
category without leaking the API token, derive it server-side and ship
just the category to the untrusted client:

```java
// On your server — derive locally, no network call:
String category = Streams.deriveLongpollCategory(serverToken, radioId);
respondWithCategory(category);    // ship to the browser

// In the browser / widget — poll directly, no api_token:
//   GET https://api.audd.io/longpoll/?category=<category>&timeout=50&since_time=<ms>
```

You're free to drive that GET however you like — `fetch()` from
JavaScript, `java.net.http.HttpClient` from a JVM widget, anything. The
SDK isn't required on the consuming side. The answer is either
`{"events":[{"timestamp":…,"data":{…}}, …]}`, where each `data` is the
body a callback URL would receive, or `{"timeout":…,"timestamp":…}` when
nothing happened. Send the newest `timestamp` as `since_time` on the next
request.

### Past plays and airplay reports

AudD stores the plays of your streams for 13 months, so you can also read
them later, without a server of your own. `streams().plays()` goes through
all the plays in a time range:

```java
import io.audd.models.StreamPlay;
import io.audd.streams.PlaysOptions;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

Instant start = Instant.parse("2026-12-20T00:00:00Z");
Instant end = start.plus(7, ChronoUnit.DAYS);

var plays = audd.streams().plays(
    PlaysOptions.builder().radioIds(42).from(start).to(end).build());
for (StreamPlay play : plays) {
    System.out.println(play.timestamp() + " "
        + play.song().artist() + " — " + play.song().title());
}
```

A play has everything that a match from a callback has, and also a `playId()`
and a `startTime()`. Leave out `radioIds` to get the plays of all your
streams, or pass several IDs. Without times, you get the last 24 hours.
`playsPage()` returns a single page with a `nextCursor()`, for example for a
web page with a "Next" button.

`streams().report()` counts the plays of each song:

```java
import io.audd.models.StreamReportRow;
import io.audd.streams.ReportOptions;

var rows = audd.streams().report(
    ReportOptions.builder(start, end).groupBy("song").build());
for (StreamReportRow row : rows) {
    System.out.println(row.plays() + " " + row.artist() + " — " + row.title());
}
```

Without `groupBy`, there's a row for each stream, song and day. The days are
in UTC, or in the time zone that you set as `timezone`, for example
`Europe/Berlin`. If you set one, let the report begin and end at midnight
there, too: otherwise, the first and the last day aren't complete.

`reportFile()` gets the report as a CSV or Excel file:

```java
import io.audd.models.StreamReportFile;
import java.nio.file.Files;
import java.nio.file.Path;

StreamReportFile file = audd.streams().reportFile(
    ReportOptions.builder(start, end).build(), "xlsx");
Files.write(Path.of(file.filename()), file.content());
```

A report can cover up to 93 days, and `plays()` any number of days. The first
stored plays are from December 19, 2026, and plays are stored only while your
account has a callback URL (`https://audd.tech/empty/` is enough). With
`AsyncAudD`, every method returns a `CompletableFuture`, and `plays()` passes
the plays to a function of yours, one after another. The
[docs](https://docs.audd.io/streams#past-plays-and-airplay-reports) have all
the fields.

## Custom catalog (advanced)

> This is **not** how you submit audio for music recognition. For that,
> use `audd.recognize(...)` (or `audd.recognizeEnterprise(...)` for
> longer audio files). The custom-catalog endpoint manipulates
> your **private fingerprint catalog** so AudD's recognition can later
> identify *your own* tracks for *your account only*. Requires special
> access — contact api@audd.io if you need it enabled. With this access,
> `audd.recognize(...)` searches your songs instead of our music database.

```java
audd.customCatalog().add(146, Path.of("track.mp3"));

for (CatalogSong song : audd.customCatalog().list()) {
    System.out.println(song.audioId() + " " + song.durationMs());
}

audd.customCatalog().delete(146);
```

The formats and the limits are in the [documentation](https://docs.audd.io/upload_audio_endpoint).

`add` is sent once and never retried automatically: check the error before
sending it again (an upload to an `audio_id` that already holds a song
replaces it).

`audd.advanced().rawRequest(method, params)` is the escape hatch for
any AudD endpoint not yet wrapped by typed methods on this SDK. It returns
the JSON body as the server sent it, error bodies included, so check its
`status` field.

## License & support

- Issues: <https://github.com/AudDMusic/audd-java/issues>
- Security: see [SECURITY.md](./SECURITY.md)
- License: MIT (see [LICENSE](./LICENSE))
