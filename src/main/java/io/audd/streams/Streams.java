package io.audd.streams;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.audd.errors.AudDApiError;
import io.audd.errors.AudDConnectionError;
import io.audd.errors.AudDInvalidRequestError;
import io.audd.errors.AudDSerializationError;
import io.audd.internal.HttpClient;
import io.audd.internal.HttpResponse;
import io.audd.internal.Json;
import io.audd.internal.ResponseDecoder;
import io.audd.internal.RetryPolicy;
import io.audd.models.CallbackEvent;
import io.audd.models.Stream;
import io.audd.models.StreamPlay;
import io.audd.models.StreamPlaysPage;
import io.audd.models.StreamReportFile;
import io.audd.models.StreamReportRow;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Sync streams namespace. */
public final class Streams {
    private static final ObjectMapper MAPPER = Json.mapper();
    private static final int NO_CALLBACK_ERROR_CODE = 19;

    static final String PREFLIGHT_NO_CALLBACK_HINT =
        "Longpoll won't deliver events because no callback URL is configured for this account. "
        + "Set one first via streams.setCallbackUrl(...) — `https://audd.tech/empty/` is fine if "
        + "you only want longpolling and don't need a real receiver. "
        + "To skip this check, set skipCallbackCheck=true on LongpollOptions.";

    private final HttpClient http;
    private final RetryPolicy readPolicy;
    private final RetryPolicy mutatingPolicy;
    private final Supplier<String> apiTokenSupplier;
    private final Consumer<String> onDeprecation;
    private final String apiBase;

    public Streams(HttpClient http, RetryPolicy readPolicy, RetryPolicy mutatingPolicy,
                   String apiToken, Consumer<String> onDeprecation, String apiBase) {
        this(http, readPolicy, mutatingPolicy, () -> apiToken, onDeprecation, apiBase);
    }

    /**
     * Variant that takes a {@link Supplier} so the longpoll-category derivation
     * picks up the latest token after {@link io.audd.AudD#setApiToken(String)}.
     */
    public Streams(HttpClient http, RetryPolicy readPolicy, RetryPolicy mutatingPolicy,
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

    /** Parse a callback POST body (already-parsed JSON tree) into a typed event. */
    public static CallbackEvent parseCallback(JsonNode body) {
        return CallbackHelpers.parseCallback(body);
    }

    /** Parse a callback POST body (raw bytes) into a typed event. */
    public static CallbackEvent parseCallback(byte[] body) {
        return CallbackHelpers.parseCallback(body);
    }

    /**
     * Parse a callback POST body from an {@link InputStream}. Reads to EOF;
     * does NOT close the stream. Use this from servlet/HTTP-handler code:
     *
     * <pre>{@code
     * try (InputStream in = httpRequest.getInputStream()) {
     *     CallbackEvent event = Streams.parseCallback(in);
     *     ...
     * }
     * }</pre>
     */
    public static CallbackEvent parseCallback(InputStream body) {
        return CallbackHelpers.parseCallback(body);
    }

    /**
     * Compute the 9-char longpoll category for a token + a radio_id, locally
     * and without a network call.
     */
    public static String deriveLongpollCategory(String apiToken, int radioId) {
        return CallbackHelpers.deriveLongpollCategory(apiToken, radioId);
    }

    /** {@link #deriveLongpollCategory(String, int)} for a {@code long} radio_id. */
    public static String deriveLongpollCategory(String apiToken, long radioId) {
        return CallbackHelpers.deriveLongpollCategory(apiToken, radioId);
    }

    public void setCallbackUrl(String url) {
        setCallbackUrl(url, null, null);
    }

    public void setCallbackUrl(String url, List<String> returnMetadata) {
        setCallbackUrl(url, returnMetadata, null);
    }

    /**
     * Set the per-account callback URL.
     * If {@code returnMetadata} is non-null, it is appended as {@code ?return=...}
     * to the URL before sending. If the URL already has a {@code return} query
     * parameter, this throws — refusing to silently overwrite.
     *
     * @param extraParameters additional form fields the typed params don't cover.
     *   Typed params ({@code url}) win on collision.
     */
    public void setCallbackUrl(String url, List<String> returnMetadata, Map<String, String> extraParameters) {
        String mergedUrl = CallbackHelpers.addReturnToUrl(url, returnMetadata);
        Map<String, String> data = new HashMap<>();
        if (extraParameters != null) data.putAll(extraParameters);
        data.put("url", mergedUrl);
        post("setCallbackUrl", data, mutatingPolicy);
    }

    public String getCallbackUrl() {
        JsonNode body = post("getCallbackUrl", Collections.emptyMap(), readPolicy);
        return body.path("result").asText("");
    }

    public void add(AddStreamRequest req) {
        Map<String, String> data = new HashMap<>();
        if (req.extraParameters() != null) data.putAll(req.extraParameters());
        data.put("url", req.url());
        data.put("radio_id", String.valueOf(req.radioIdValue()));
        if (req.callbacks() != null) data.put("callbacks", req.callbacks());
        post("addStream", data, mutatingPolicy);
    }

    public void setUrl(int radioId, String url) {
        setUrl((long) radioId, url);
    }

    public void setUrl(long radioId, String url) {
        Map<String, String> data = new HashMap<>();
        data.put("radio_id", String.valueOf(radioId));
        data.put("url", url);
        post("setStreamUrl", data, mutatingPolicy);
    }

    public void delete(int radioId) {
        delete((long) radioId);
    }

    public void delete(long radioId) {
        Map<String, String> data = new HashMap<>();
        data.put("radio_id", String.valueOf(radioId));
        post("deleteStream", data, mutatingPolicy);
    }

    public List<Stream> list() {
        JsonNode body = post("getStreams", Collections.emptyMap(), readPolicy);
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
    }

    /** All the plays of all your streams in the last 24 hours, see {@link #plays(PlaysOptions)}. */
    public Iterable<StreamPlay> plays() {
        return plays(PlaysOptions.defaults());
    }

    /**
     * All the plays of your streams in a time range, one after another. AudD
     * stores the plays of all streams for 13 months, if the account has a
     * callback URL (the first ones are from December 19, 2026).
     *
     * <pre>{@code
     * Instant start = ZonedDateTime.of(2026, 12, 20, 0, 0, 0, 0, ZoneId.of("Europe/Berlin")).toInstant();
     * PlaysOptions day = PlaysOptions.builder()
     *     .radioIds(7)
     *     .from(start)
     *     .to(start.plus(1, ChronoUnit.DAYS))
     *     .build();
     * for (StreamPlay play : audd.streams().plays(day)) {
     *     System.out.println(play.timestamp() + " " + play.song().title());
     * }
     * }</pre>
     *
     * <p>The plays are requested page by page while the loop runs. That's why
     * errors come out of the loop, as the same exceptions as from the other
     * methods here. Another loop over the same {@code Iterable} starts from
     * the beginning, with new requests.</p>
     *
     * @throws IllegalArgumentException if the time range is longer than 100
     *     years. For all plays until now, leave out {@code to}.
     */
    public Iterable<StreamPlay> plays(PlaysOptions opts) {
        StreamHistory.playsRequests(opts, Instant.now()); // refuses a wrong time range here, before the loop
        return () -> new PlaysIterator(StreamHistory.playsRequests(opts, Instant.now()));
    }

    /**
     * One page of the plays of your streams, for example for a web page with
     * a "Next" button. {@link #plays(PlaysOptions)} gets all the pages.
     */
    public StreamPlaysPage playsPage(PlaysPageOptions opts) {
        return playsPage(StreamHistory.playsPageFields(opts));
    }

    private StreamPlaysPage playsPage(Map<String, String> data) {
        return StreamHistory.parsePlaysPage(postAndWait("getStreamPlays", data, StreamHistory.PLAYS_WAIT_MS));
    }

    /** How often each song was played: a row for each stream, song and day, or as you group them. */
    public List<StreamReportRow> report(ReportOptions opts) {
        return StreamHistory.parseReport(
            postAndWait("getStreamReport", StreamHistory.reportFields(opts), StreamHistory.REPORT_WAIT_MS));
    }

    /**
     * The same report as {@link #report} as a CSV or Excel file:
     *
     * <pre>{@code
     * StreamReportFile file = audd.streams().reportFile(options, "xlsx");
     * Files.write(Path.of(file.filename()), file.content());
     * }</pre>
     *
     * @param format {@code "csv"} or {@code "xlsx"}
     */
    public StreamReportFile reportFile(ReportOptions opts, String format) {
        Map<String, String> data = StreamHistory.reportFileFields(opts, format);
        HttpResponse resp = send(readPolicy,
            () -> http.postForFile(apiBase + "/getStreamReport/", data, StreamHistory.REPORT_WAIT_MS));
        return StreamHistory.parseReportFile(resp, format, onDeprecation);
    }

    /** Goes through all the plays, and requests the next page when it's needed. */
    private final class PlaysIterator implements Iterator<StreamPlay> {
        /** The next request of each part of the time range that isn't done. */
        private final Deque<Map<String, String>> requests;
        private Iterator<StreamPlay> page = Collections.emptyIterator();

        PlaysIterator(Deque<Map<String, String>> requests) { this.requests = requests; }

        @Override
        public boolean hasNext() {
            while (!page.hasNext() && !requests.isEmpty()) {
                Map<String, String> request = requests.removeFirst();
                try {
                    StreamPlaysPage next = playsPage(request);
                    StreamHistory.addNextPage(requests, next, request);
                    page = next.plays().iterator();
                } catch (RuntimeException e) {
                    requests.clear(); // an error is the end
                    throw e;
                }
            }
            return page.hasNext();
        }

        @Override
        public StreamPlay next() {
            if (!hasNext()) throw new NoSuchElementException();
            return page.next();
        }
    }

    /**
     * Long-poll for events on a category. Returns a {@link LongpollPoll}
     * which the caller drives by registering callbacks and calling
     * {@link LongpollPoll#run()} (or {@link LongpollPoll#runAsync()}).
     * Longpoll requests carry the category only, never the api_token.
     *
     * <p>By default performs a one-time preflight {@link #getCallbackUrl()}
     * call before subscribing: without a callback URL configured for the
     * account, longpoll might never return any events despite successful
     * song recognition. To skip the preflight, set
     * {@link LongpollOptions#skipCallbackCheck()} to true.</p>
     */
    public LongpollPoll longpoll(String category) {
        return longpoll(category, LongpollOptions.defaults());
    }

    /**
     * Long-poll for events on a stream by {@code radio_id}. Convenience
     * overload that derives the 9-char longpoll category from the
     * configured api_token + {@code radio_id} via
     * {@link #deriveLongpollCategory(int)}, then delegates to
     * {@link #longpoll(String)}.
     *
     * <p>Use the {@link #longpoll(String)} overload directly when the
     * caller has only a pre-derived category string (the tokenless
     * "share-with-browser/mobile/embedded" case).</p>
     */
    public LongpollPoll longpoll(int radioId) {
        return longpoll(deriveLongpollCategory(radioId), LongpollOptions.defaults());
    }

    /** {@link #longpoll(int)} for a {@code long} radio_id. */
    public LongpollPoll longpoll(long radioId) {
        return longpoll(deriveLongpollCategory(radioId), LongpollOptions.defaults());
    }

    public LongpollPoll longpoll(int radioId, LongpollOptions opts) {
        return longpoll(deriveLongpollCategory(radioId), opts);
    }

    /** {@link #longpoll(int, LongpollOptions)} for a {@code long} radio_id. */
    public LongpollPoll longpoll(long radioId, LongpollOptions opts) {
        return longpoll(deriveLongpollCategory(radioId), opts);
    }

    public LongpollPoll longpoll(String category, LongpollOptions opts) {
        if (!opts.skipCallbackCheck()) {
            try {
                getCallbackUrl();
            } catch (AudDApiError exc) {
                if (exc.errorCode() == NO_CALLBACK_ERROR_CODE) {
                    throw new AudDInvalidRequestError(
                        0, PREFLIGHT_NO_CALLBACK_HINT, exc.httpStatus(), exc.requestId(),
                        Collections.emptyMap(), null, null, null);
                }
                throw exc;
            }
        }
        return new LongpollPoll(http, readPolicy, apiBase, category, opts);
    }

    private JsonNode post(String path, Map<String, String> data, RetryPolicy policy) {
        HttpResponse resp = send(policy, () -> http.postForm(apiBase + "/" + path + "/", data, null));
        return ResponseDecoder.decodeOrRaise(resp, onDeprecation, false);
    }

    /** A read that the server may need some time for. */
    private JsonNode postAndWait(String path, Map<String, String> data, long waitMs) {
        HttpResponse resp = send(readPolicy, () -> http.postAndWait(apiBase + "/" + path + "/", data, waitMs));
        return ResponseDecoder.decodeOrRaise(resp, onDeprecation, false);
    }

    private static HttpResponse send(RetryPolicy policy, RetryPolicy.SyncCall call) {
        try {
            return policy.runSync(call);
        } catch (IOException e) {
            throw new AudDConnectionError(e.getMessage() == null ? "connection error" : e.getMessage(), e);
        }
    }
}
