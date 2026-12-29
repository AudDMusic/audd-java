package io.audd.streams;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.audd.errors.AudDApiError;
import io.audd.errors.AudDInvalidRequestError;
import io.audd.errors.AudDSerializationError;
import io.audd.internal.HttpClient;
import io.audd.internal.Json;
import io.audd.internal.ResponseDecoder;
import io.audd.internal.RetryPolicy;
import io.audd.models.CallbackEvent;
import io.audd.models.Stream;
import io.audd.models.StreamPlay;
import io.audd.models.StreamPlaysPage;
import io.audd.models.StreamReportFile;
import io.audd.models.StreamReportRow;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Async streams namespace. Returns {@link CompletableFuture}s. */
public final class AsyncStreams {
    private static final ObjectMapper MAPPER = Json.mapper();
    private static final int NO_CALLBACK_ERROR_CODE = 19;

    private final HttpClient http;
    private final RetryPolicy readPolicy;
    private final RetryPolicy mutatingPolicy;
    private final Supplier<String> apiTokenSupplier;
    private final Consumer<String> onDeprecation;
    private final String apiBase;

    public AsyncStreams(HttpClient http, RetryPolicy readPolicy, RetryPolicy mutatingPolicy,
                        String apiToken, Consumer<String> onDeprecation, String apiBase) {
        this(http, readPolicy, mutatingPolicy, () -> apiToken, onDeprecation, apiBase);
    }

    /** Variant that takes a {@link Supplier} so the longpoll-category derivation
     * picks up the latest token after {@link io.audd.AsyncAudD#setApiToken(String)}. */
    public AsyncStreams(HttpClient http, RetryPolicy readPolicy, RetryPolicy mutatingPolicy,
                        Supplier<String> apiTokenSupplier, Consumer<String> onDeprecation, String apiBase) {
        this.http = http;
        this.readPolicy = readPolicy;
        this.mutatingPolicy = mutatingPolicy;
        this.apiTokenSupplier = apiTokenSupplier;
        this.onDeprecation = onDeprecation;
        this.apiBase = apiBase;
    }

    /** Compute the 9-char longpoll category for this token + a radio_id. */
    public String deriveLongpollCategory(int radioId) {
        return deriveLongpollCategory((long) radioId);
    }

    /** {@link #deriveLongpollCategory(int)} for a {@code long} radio_id. */
    public String deriveLongpollCategory(long radioId) {
        return CallbackHelpers.deriveLongpollCategory(apiTokenSupplier.get(), radioId);
    }

    public static CallbackEvent parseCallback(JsonNode body) {
        return CallbackHelpers.parseCallback(body);
    }

    public static CallbackEvent parseCallback(byte[] body) {
        return CallbackHelpers.parseCallback(body);
    }

    public static CallbackEvent parseCallback(InputStream body) {
        return CallbackHelpers.parseCallback(body);
    }

    public CompletableFuture<Void> setCallbackUrl(String url) {
        return setCallbackUrl(url, null, null);
    }

    public CompletableFuture<Void> setCallbackUrl(String url, List<String> returnMetadata) {
        return setCallbackUrl(url, returnMetadata, null);
    }

    /**
     * @param extraParameters additional form fields the typed params don't cover.
     *   Typed params ({@code url}) win on collision.
     */
    public CompletableFuture<Void> setCallbackUrl(String url, List<String> returnMetadata, Map<String, String> extraParameters) {
        String merged = CallbackHelpers.addReturnToUrl(url, returnMetadata);
        Map<String, String> data = new HashMap<>();
        if (extraParameters != null) data.putAll(extraParameters);
        data.put("url", merged);
        return post("setCallbackUrl", data, mutatingPolicy).thenApply(b -> null);
    }

    public CompletableFuture<String> getCallbackUrl() {
        return post("getCallbackUrl", Collections.emptyMap(), readPolicy)
                .thenApply(body -> body.path("result").asText(""));
    }

    public CompletableFuture<Void> add(AddStreamRequest req) {
        Map<String, String> data = new HashMap<>();
        if (req.extraParameters() != null) data.putAll(req.extraParameters());
        data.put("url", req.url());
        data.put("radio_id", String.valueOf(req.radioIdValue()));
        if (req.callbacks() != null) data.put("callbacks", req.callbacks());
        return post("addStream", data, mutatingPolicy).thenApply(b -> null);
    }

    public CompletableFuture<Void> setUrl(int radioId, String url) {
        return setUrl((long) radioId, url);
    }

    public CompletableFuture<Void> setUrl(long radioId, String url) {
        Map<String, String> data = new HashMap<>();
        data.put("radio_id", String.valueOf(radioId));
        data.put("url", url);
        return post("setStreamUrl", data, mutatingPolicy).thenApply(b -> null);
    }

    public CompletableFuture<Void> delete(int radioId) {
        return delete((long) radioId);
    }

    public CompletableFuture<Void> delete(long radioId) {
        Map<String, String> data = new HashMap<>();
        data.put("radio_id", String.valueOf(radioId));
        return post("deleteStream", data, mutatingPolicy).thenApply(b -> null);
    }

    public CompletableFuture<List<Stream>> list() {
        return post("getStreams", Collections.emptyMap(), readPolicy).thenApply(body -> {
            JsonNode arr = body.path("result");
            List<Stream> out = new ArrayList<>();
            if (arr == null || !arr.isArray()) return out;
            for (JsonNode el : arr) {
                try {
                    Stream s = MAPPER.treeToValue(el, Stream.class);
                    if (s != null) s.setRawResponse(el);
                    out.add(s);
                } catch (Exception e) {
                    throw new AudDSerializationError("Failed to decode Stream", el == null ? "" : el.toString());
                }
            }
            return out;
        });
    }

    /** All the plays of all your streams in the last 24 hours, see {@link #plays(PlaysOptions, Consumer)}. */
    public CompletableFuture<Void> plays(Consumer<? super StreamPlay> consumer) {
        return plays(PlaysOptions.defaults(), consumer);
    }

    /**
     * All the plays of your streams in a time range: {@code consumer} gets
     * them one after another.
     *
     * <pre>{@code
     * audd.streams()
     *     .plays(options, play -> System.out.println(play.timestamp() + " " + play.song().title()))
     *     .thenRun(() -> System.out.println("That's all."));
     * }</pre>
     *
     * <p>The future ends after the last play. The next page is requested when
     * {@code consumer} has had all the plays of the page before. After an
     * error, also one from {@code consumer}, the future fails with it, and
     * nothing more is requested; the same if you cancel the future. For the
     * time range and what is stored, see {@link Streams#plays(PlaysOptions)}.</p>
     *
     * @throws IllegalArgumentException if the time range is longer than 100
     *     years. For all plays until now, leave out {@code to}.
     */
    public CompletableFuture<Void> plays(PlaysOptions opts, Consumer<? super StreamPlay> consumer) {
        Objects.requireNonNull(consumer, "consumer");
        CompletableFuture<Void> done = new CompletableFuture<>();
        readPlays(StreamHistory.playsRequests(opts, Instant.now()), consumer, done);
        return done;
    }

    private void readPlays(Deque<Map<String, String>> requests, Consumer<? super StreamPlay> consumer,
                           CompletableFuture<Void> done) {
        if (requests.isEmpty()) {
            done.complete(null);
            return;
        }
        Map<String, String> request = requests.removeFirst();
        playsPage(request).thenAccept(page -> {
            for (StreamPlay play : page.plays()) {
                if (done.isDone()) return; // cancelled
                consumer.accept(play);
            }
            StreamHistory.addNextPage(requests, page, request);
            if (!done.isDone()) readPlays(requests, consumer, done);
        }).exceptionally(error -> {
            done.completeExceptionally(error);
            return null;
        });
    }

    /** Async variant of {@link Streams#playsPage}. */
    public CompletableFuture<StreamPlaysPage> playsPage(PlaysPageOptions opts) {
        return playsPage(StreamHistory.playsPageFields(opts));
    }

    private CompletableFuture<StreamPlaysPage> playsPage(Map<String, String> data) {
        return postAndWait("getStreamPlays", data, StreamHistory.PLAYS_WAIT_MS)
                .thenApply(StreamHistory::parsePlaysPage);
    }

    /** Async variant of {@link Streams#report}. */
    public CompletableFuture<List<StreamReportRow>> report(ReportOptions opts) {
        return postAndWait("getStreamReport", StreamHistory.reportFields(opts), StreamHistory.REPORT_WAIT_MS)
                .thenApply(StreamHistory::parseReport);
    }

    /** Async variant of {@link Streams#reportFile}. */
    public CompletableFuture<StreamReportFile> reportFile(ReportOptions opts, String format) {
        Map<String, String> data = StreamHistory.reportFileFields(opts, format);
        return readPolicy
                .runAsync(() -> http.postForFileAsync(apiBase + "/getStreamReport/", data, StreamHistory.REPORT_WAIT_MS))
                .thenApply(resp -> StreamHistory.parseReportFile(resp, format, onDeprecation));
    }

    /**
     * Async preflight, then construct a {@link LongpollPoll}. The returned
     * future completes with a poll that the caller drives via
     * {@link LongpollPoll#onMatch}, {@link LongpollPoll#onNotification},
     * {@link LongpollPoll#onError} and {@link LongpollPoll#runAsync()}.
     *
     * <p>If the account has no callback URL configured, the future fails
     * with an {@link AudDInvalidRequestError} carrying a remediation hint.
     * Set {@link LongpollOptions#skipCallbackCheck()} to {@code true} to
     * bypass the preflight.</p>
     */
    public CompletableFuture<LongpollPoll> longpoll(String category) {
        return longpoll(category, LongpollOptions.defaults());
    }

    /**
     * Async convenience overload: derive the 9-char longpoll category from
     * the configured api_token + {@code radio_id} and then delegate to
     * {@link #longpoll(String)}. Use the string-keyed overload directly
     * for the tokenless "share-with-browser/mobile/embedded" path.
     */
    public CompletableFuture<LongpollPoll> longpoll(int radioId) {
        return longpoll(deriveLongpollCategory(radioId), LongpollOptions.defaults());
    }

    /** {@link #longpoll(int)} for a {@code long} radio_id. */
    public CompletableFuture<LongpollPoll> longpoll(long radioId) {
        return longpoll(deriveLongpollCategory(radioId), LongpollOptions.defaults());
    }

    public CompletableFuture<LongpollPoll> longpoll(int radioId, LongpollOptions opts) {
        return longpoll(deriveLongpollCategory(radioId), opts);
    }

    /** {@link #longpoll(int, LongpollOptions)} for a {@code long} radio_id. */
    public CompletableFuture<LongpollPoll> longpoll(long radioId, LongpollOptions opts) {
        return longpoll(deriveLongpollCategory(radioId), opts);
    }

    public CompletableFuture<LongpollPoll> longpoll(String category, LongpollOptions opts) {
        CompletableFuture<Void> preflight;
        if (!opts.skipCallbackCheck()) {
            preflight = getCallbackUrl().handle((u, exc) -> {
                if (exc == null) return null;
                Throwable cause = unwrap(exc);
                if (cause instanceof AudDApiError && ((AudDApiError) cause).errorCode() == NO_CALLBACK_ERROR_CODE) {
                    AudDApiError api = (AudDApiError) cause;
                    throw new AudDInvalidRequestError(0, Streams.PREFLIGHT_NO_CALLBACK_HINT,
                            api.httpStatus(), api.requestId(),
                            Collections.emptyMap(), null, null, null);
                }
                if (cause instanceof RuntimeException) throw (RuntimeException) cause;
                throw new RuntimeException(cause);
            });
        } else {
            preflight = CompletableFuture.completedFuture(null);
        }
        return preflight.thenApply(_v -> new LongpollPoll(http, readPolicy, apiBase, category, opts));
    }

    private static Throwable unwrap(Throwable t) {
        while (t instanceof java.util.concurrent.CompletionException && t.getCause() != null) t = t.getCause();
        return t;
    }

    private CompletableFuture<JsonNode> post(String path, Map<String, String> data, RetryPolicy policy) {
        return policy.runAsync(() -> http.postFormAsync(apiBase + "/" + path + "/", data, null))
                .thenApply(resp -> ResponseDecoder.decodeOrRaise(resp, onDeprecation, false));
    }

    /** A read that the server may need some time for. */
    private CompletableFuture<JsonNode> postAndWait(String path, Map<String, String> data, long waitMs) {
        return readPolicy.runAsync(() -> http.postAndWaitAsync(apiBase + "/" + path + "/", data, waitMs))
                .thenApply(resp -> ResponseDecoder.decodeOrRaise(resp, onDeprecation, false));
    }
}
