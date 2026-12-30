package io.audd.customcatalog;

import io.audd.AsyncAudD;
import io.audd.AudD;
import io.audd.RecognizeOptions;
import io.audd.errors.AudDConnectionError;
import io.audd.errors.AudDCustomCatalogAccessError;
import io.audd.errors.AudDException;
import io.audd.errors.AudDInvalidAudioError;
import io.audd.errors.AudDServerError;
import io.audd.models.CatalogSong;
import io.audd.models.RecognitionResult;
import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.net.ServerSocket;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The catalog's methods with both clients: listing, deleting, and what is the same for all of them. */
class CatalogSongsTest {
    private static final byte[] AUDIO = "audio".getBytes();

    @Retention(RetentionPolicy.RUNTIME)
    @ParameterizedTest(name = "async: {0}")
    @ValueSource(booleans = {false, true})
    private @interface BothClients {}

    private MockWebServer server;
    private String base;

    @BeforeEach
    void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        base = server.url("/").toString().replaceAll("/$", "");
    }

    @AfterEach
    void tearDown() throws Exception {
        server.shutdown();
    }

    private AudD.Builder client() {
        return AudD.builder().apiToken("tk").apiBase(base).maxRetries(3).backoffFactorMs(1);
    }

    /** The methods of one of the two clients. With the async one, a call waits for its result. */
    private static final class Api implements AutoCloseable {
        private final AudD blocking;
        private final AsyncAudD async;

        Api(AudD.Builder client, boolean async) {
            this.blocking = async ? null : client.build();
            this.async = async ? client.buildAsync() : null;
        }

        private static <T> T await(CompletableFuture<T> result) {
            try {
                return result.join();
            } catch (CompletionException e) {
                throw (AudDException) e.getCause();
            }
        }

        void add(long audioId, Object source) {
            if (async != null) await(async.customCatalog().add(audioId, source));
            else blocking.customCatalog().add(audioId, source);
        }

        List<CatalogSong> list() {
            return async != null ? await(async.customCatalog().list()) : blocking.customCatalog().list();
        }

        void delete(long audioId) {
            if (async != null) await(async.customCatalog().delete(audioId));
            else blocking.customCatalog().delete(audioId);
        }

        RecognitionResult recognizeAll(String url) {
            RecognizeOptions all = RecognizeOptions.builder().extraParameters(Map.of("all", "true")).build();
            return async != null ? await(async.recognize(url, all)) : blocking.recognize(url, all);
        }

        Map<String, Runnable> calls() {
            return new TreeMap<>(Map.of("add", () -> add(7, AUDIO), "list", this::list, "delete", () -> delete(7)));
        }

        @Override public void close() {
            if (async != null) async.close();
            else blocking.close();
        }
    }

    private static MockResponse success(String result) {
        return new MockResponse().setBody("{\"status\":\"success\",\"result\":" + result + "}");
    }

    private static MockResponse failure(int code) {
        return new MockResponse().setBody(
            "{\"status\":\"error\",\"error\":{\"error_code\":" + code + ",\"error_message\":\"a reason\"}}");
    }

    @BothClients
    void list_returnsTheSongs(boolean async) throws Exception {
        server.enqueue(success("[{\"audio_id\":7,\"duration_ms\":238034,\"added\":\"2026-12-30\"},"
            + "{\"audio_id\":5000000000,\"duration_ms\":215102}]"));
        try (Api api = new Api(client(), async)) {
            List<CatalogSong> songs = api.list();
            assertThat(songs).extracting(CatalogSong::audioId).containsExactly(7L, 5_000_000_000L);
            assertThat(songs).extracting(CatalogSong::durationMs).containsExactly(238034L, 215102L);
            assertThat(songs.get(0).extras()).containsExactly(Map.entry("added", "2026-12-30"));
            assertThat(songs.get(1).rawResponse().path("duration_ms").asInt()).isEqualTo(215102);
        }
        RecordedRequest request = server.takeRequest();
        assertThat(request.getPath()).isEqualTo("/list/");
        assertThat(request.getBody().readUtf8()).contains("api_token").doesNotContain("audio_id");
    }

    @BothClients
    void list_neverFailsOverAnOddResult(boolean async) {
        try (Api api = new Api(client(), async)) {
            for (String odd : List.of("[]", "null", "\"nothing\"", "7", "{}")) {
                server.enqueue(success(odd));
                assertThat(api.list()).as(odd).isEmpty();
            }
            server.enqueue(success("[{\"audio_id\":\"7\",\"duration_ms\":\"238034\"},\"?\",null,{\"audio_id\":8}]"));
            List<CatalogSong> songs = api.list();
            assertThat(songs).extracting(CatalogSong::audioId).containsExactly(7L, 8L);
            assertThat(songs).extracting(CatalogSong::durationMs).containsExactly(238034L, null);
        }
    }

    @BothClients
    void delete_sendsTheId(boolean async) throws Exception {
        server.enqueue(success("null"));
        try (Api api = new Api(client(), async)) {
            api.delete(5_000_000_000L);
        }
        RecordedRequest request = server.takeRequest();
        assertThat(request.getPath()).isEqualTo("/delete/");
        assertThat(request.getBody().readUtf8()).contains("audio_id", "5000000000", "api_token");
    }

    /** {@code list} is sent again like every read, {@code delete} only if nothing was sent, and {@code add} never. */
    @BothClients
    void whatIsSentAgain(boolean async) {
        try (Api api = new Api(client(), async)) {
            api.calls().forEach((name, call) -> {
                int before = server.getRequestCount();
                int expected = name.equals("list") ? 3 : 1;
                for (int i = 0; i < expected; i++) server.enqueue(new MockResponse().setResponseCode(502));
                assertThatThrownBy(call::run).as(name).isInstanceOf(AudDServerError.class);
                assertThat(server.getRequestCount() - before).as("%s after a 502", name).isEqualTo(expected);

                for (int i = 0; i < expected; i++) {
                    server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
                }
                assertThatThrownBy(call::run).as(name).isInstanceOf(AudDConnectionError.class);
                assertThat(server.getRequestCount() - before).as("%s without an answer", name).isEqualTo(2 * expected);
            });
        }
    }

    @BothClients
    void withoutAConnection_onlyAnUploadIsNotSentAgain(boolean async) throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            base = "http://127.0.0.1:" + socket.getLocalPort();
        }
        List<String> attempts = new CopyOnWriteArrayList<>();
        OkHttpClient own = new OkHttpClient.Builder().addInterceptor(chain -> {
            attempts.add(chain.request().url().encodedPath());
            return chain.proceed(chain.request());
        }).build();
        try (Api api = new Api(client().httpClient(own), async)) {
            api.calls().forEach((name, call) ->
                assertThatThrownBy(call::run).as(name).isInstanceOf(AudDConnectionError.class));
        }
        assertThat(attempts).containsExactly("/upload/", "/delete/", "/delete/", "/delete/", "/list/", "/list/", "/list/");
    }

    @BothClients
    void everyMethod_saysThatTheAccountHasNoAccess(boolean async) {
        try (Api api = new Api(client(), async)) {
            api.calls().forEach((name, call) -> {
                server.enqueue(failure(905));
                assertThatThrownBy(call::run).as(name)
                    .isInstanceOfSatisfying(AudDCustomCatalogAccessError.class, e -> assertThat(e.errorCode()).isEqualTo(905))
                    .hasMessageContaining("Using a custom catalog requires")
                    .hasMessageContaining("api@audd.io");
            });
        }
    }

    @BothClients
    void add_explainsThatAFileIsTooLarge(boolean async) {
        server.enqueue(new MockResponse().setResponseCode(413).setBody("<html>413 Request Entity Too Large</html>"));
        try (Api api = new Api(client(), async)) {
            assertThatThrownBy(() -> api.add(1, AUDIO))
                .isInstanceOfSatisfying(AudDInvalidAudioError.class, e -> assertThat(e.httpStatus()).isEqualTo(413))
                .hasMessageContaining("too large").hasMessageContaining("URL");
        }
    }

    /** The API can take a minute to answer. */
    @BothClients
    void everyMethod_waitsLongerThanTheServer(boolean async) {
        // The standard timeout, and how long the calls wait with it, in seconds.
        for (int[] limits : new int[][] {{1, 90}, {120, 120}, {0, 0}}) {
            List<Integer> waits = new CopyOnWriteArrayList<>();
            OkHttpClient own = new OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).addInterceptor(chain -> {
                waits.add(chain.readTimeoutMillis());
                waits.add((int) TimeUnit.NANOSECONDS.toMillis(chain.call().timeout().timeoutNanos()));
                return chain.proceed(chain.request());
            }).build();
            try (Api api = new Api(client().standardTimeoutSeconds(limits[0]).httpClient(own), async)) {
                api.calls().forEach((name, call) -> {
                    waits.clear();
                    server.enqueue(success("[]"));
                    call.run();
                    assertThat(waits).as("%s with %d s", name, limits[0]).containsExactly(1000 * limits[1], 0);
                });
            }
        }
    }

    /** With {@code all=true}, a custom catalog returns a list: the first match counts. */
    @BothClients
    void recognize_takesTheFirstOfSeveralMatches(boolean async) {
        try (Api api = new Api(client(), async)) {
            server.enqueue(success("[{\"score\":100,\"timecode\":\"01:03\",\"audio_id\":51885},{\"score\":90,\"audio_id\":7}]"));
            RecognitionResult first = api.recognizeAll("https://x.mp3");
            assertThat(first.audioId()).isEqualTo(51885);
            assertThat(first.rawResponse().path("score").asInt()).isEqualTo(100);
            for (String none : List.of("[]", "[\"?\"]", "[null]", "[[]]")) {
                server.enqueue(success(none));
                assertThat(api.recognizeAll("https://x.mp3")).as(none).isNull();
            }
        }
    }
}
