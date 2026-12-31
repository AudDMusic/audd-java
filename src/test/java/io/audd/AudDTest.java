package io.audd;

import io.audd.errors.AudDAuthenticationError;
import io.audd.errors.AudDInvalidRequestError;
import io.audd.errors.AudDSerializationError;
import io.audd.errors.AudDServerError;
import io.audd.models.EnterpriseMatch;
import io.audd.models.RecognitionResult;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AudDTest {
    private MockWebServer server;
    private AudD audd;

    @BeforeEach
    void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        audd = AudD.builder()
            .apiToken("test")
            .apiBase(server.url("/").toString().replaceAll("/$", ""))
            .enterpriseBase(server.url("/").toString().replaceAll("/$", ""))
            .maxRetries(1)
            .backoffFactorMs(1)
            .build();
    }

    @AfterEach
    void tearDown() throws Exception {
        audd.close();
        server.shutdown();
    }

    @Test
    void recognize_publicMatch_returnsTypedResult() throws Exception {
        server.enqueue(new MockResponse().setBody(
            "{\"status\":\"success\",\"result\":{\"timecode\":\"00:56\",\"artist\":\"Tears For Fears\","
            + "\"title\":\"Everybody Wants To Rule The World\",\"song_link\":\"https://lis.tn/NbkVb\"}}"));

        RecognitionResult r = audd.recognize("https://example.com/audio.mp3");
        assertThat(r).isNotNull();
        assertThat(r.artist()).isEqualTo("Tears For Fears");
        assertThat(r.title()).isEqualTo("Everybody Wants To Rule The World");
        assertThat(r.thumbnailUrl()).isEqualTo("https://lis.tn/NbkVb?thumb");

        RecordedRequest req = server.takeRequest();
        String body = req.getBody().readUtf8();
        assertThat(body).contains("api_token").contains("test");
        assertThat(body).contains("url").contains("https://example.com/audio.mp3");
    }

    @Test
    void recognize_noMatchReturnsNull() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"status\":\"success\",\"result\":null}"));
        RecognitionResult r = audd.recognize("https://example.com/audio.mp3");
        assertThat(r).isNull();
    }

    @Test
    void recognize_900ErrorRaisesAuthenticationError() throws Exception {
        server.enqueue(new MockResponse().setBody(
            "{\"status\":\"error\",\"error\":{\"error_code\":900,\"error_message\":\"bad token\"}}"));
        assertThatThrownBy(() -> audd.recognize("https://example.com/audio.mp3"))
            .isInstanceOf(AudDAuthenticationError.class);
    }

    @Test
    void recognize_appliesReturnAndMarketOptions() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"status\":\"success\",\"result\":null}"));

        audd.recognize("https://example.com/audio.mp3",
            RecognizeOptions.builder().returnMetadata("apple_music", "spotify").market("gb").build());

        RecordedRequest req = server.takeRequest();
        String body = req.getBody().readUtf8();
        assertThat(body).contains("apple_music,spotify");
        assertThat(body).contains("market").contains("gb");
    }

    @Test
    void recognize_502NonJsonRaisesServerErrorPreservingStatus() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(502).setBody("<html>bad gateway</html>"));
        assertThatThrownBy(() -> audd.recognize("https://example.com/audio.mp3"))
            .isInstanceOfSatisfying(AudDServerError.class, e -> {
                assertThat(e.httpStatus()).isEqualTo(502);
            });
    }

    @Test
    void recognize_2xxNonJsonRaisesSerializationError() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("<html>not json</html>"));
        assertThatThrownBy(() -> audd.recognize("https://example.com/audio.mp3"))
            .isInstanceOf(AudDSerializationError.class);
    }

    @Test
    void recognize_code51WithResult_emitsDeprecationAndReturnsResult() throws Exception {
        AtomicReference<String> deprecationMessage = new AtomicReference<>();
        AudD local = AudD.builder()
            .apiToken("test")
            .apiBase(server.url("/").toString().replaceAll("/$", ""))
            .maxRetries(1)
            .backoffFactorMs(1)
            .onDeprecation(deprecationMessage::set)
            .build();
        try {
            server.enqueue(new MockResponse().setBody(
                "{\"status\":\"error\",\"error\":{\"error_code\":51,\"error_message\":\"deprecated param\"},"
                + "\"result\":{\"timecode\":\"00:56\",\"artist\":\"X\",\"title\":\"Y\"}}"));
            RecognitionResult r = local.recognize("https://example.com/audio.mp3");
            assertThat(r).isNotNull();
            assertThat(r.artist()).isEqualTo("X");
            assertThat(deprecationMessage.get()).contains("deprecated param");
        } finally {
            local.close();
        }
    }

    @Test
    void aResultOfTheWrongKind_isNoMatch() throws Exception {
        for (String result : List.of("[]", "\"x\"", "7", "true")) {
            server.enqueue(new MockResponse().setBody("{\"status\":\"success\",\"result\":" + result + "}"));
            assertThat(audd.recognize("https://example.com/audio.mp3")).as(result).isNull();
        }
        server.enqueue(new MockResponse().setBody("{\"status\":\"success\",\"result\":"
            + "[1,null,\"x\",{\"offset\":\"00:00\",\"songs\":[{\"title\":\"T\"}]}]}"));
        assertThat(audd.recognizeEnterprise("https://example.com/audio.mp3")).hasSize(1);
    }

    @Test
    void aResultOfTheWrongKind_isNoMatch_async() throws Exception {
        String base = server.url("/").toString().replaceAll("/$", "");
        try (AsyncAudD async = AudD.builder().apiToken("test").apiBase(base).enterpriseBase(base).maxRetries(1).buildAsync()) {
            server.enqueue(new MockResponse().setBody("{\"status\":\"success\",\"result\":[]}"));
            assertThat(async.recognize("https://example.com/audio.mp3").get()).isNull();
            server.enqueue(new MockResponse().setBody("{\"status\":\"success\",\"result\":"
                + "[1,null,\"x\",{\"offset\":\"00:00\",\"songs\":[{\"title\":\"T\"}]}]}"));
            assertThat(async.recognizeEnterprise("https://example.com/audio.mp3").get()).hasSize(1);
        }
    }

    @Test
    void recognize_warning51_reachesOnDeprecation() throws Exception {
        List<String> seen = new ArrayList<>();
        try (AudD local = AudD.builder().apiToken("test")
                .apiBase(server.url("/").toString().replaceAll("/$", "")).onDeprecation(seen::add).build()) {
            for (String result : List.of("{\"title\":\"T\"}", "null")) {   // a match, no match
                server.enqueue(new MockResponse().setBody("{\"status\":\"success\",\"result\":" + result
                    + ",\"warning\":{\"error_code\":51,\"error_message\":\"you used deprecated parameters\"}}"));
            }
            server.enqueue(new MockResponse().setBody("{\"status\":\"success\",\"result\":null,\"warning\":\"text\"}"));

            assertThat(local.recognize("https://example.com/audio.mp3").title()).isEqualTo("T");
            assertThat(local.recognize("https://example.com/audio.mp3")).isNull();
            assertThat(local.recognize("https://example.com/audio.mp3")).isNull();
        }
        assertThat(seen).containsExactly("you used deprecated parameters", "you used deprecated parameters");
    }

    @Test
    void recognize_warning51_isLoggedWithoutAHook() throws Exception {
        List<String> logged = new ArrayList<>();
        java.util.logging.Handler handler = new java.util.logging.Handler() {
            @Override public void publish(java.util.logging.LogRecord r) { logged.add(r.getLevel() + ": " + r.getMessage()); }
            @Override public void flush() { }
            @Override public void close() { }
        };
        java.util.logging.Logger logger = java.util.logging.Logger.getLogger("io.audd");
        logger.addHandler(handler);
        try {
            server.enqueue(new MockResponse().setBody("{\"status\":\"success\",\"result\":null,"
                + "\"warning\":{\"error_code\":51,\"error_message\":\"you used deprecated parameters\"}}"));
            audd.recognize("https://example.com/audio.mp3");
        } finally {
            logger.removeHandler(handler);
        }
        assertThat(logged).containsExactly("WARNING: you used deprecated parameters");
    }

    @Test
    void recognize_code51WithoutResult_throwsInvalidRequest() throws Exception {
        server.enqueue(new MockResponse().setBody(
            "{\"status\":\"error\",\"error\":{\"error_code\":51,\"error_message\":\"deprecated param\"}}"));
        assertThatThrownBy(() -> audd.recognize("https://example.com/audio.mp3"))
            .isInstanceOf(AudDInvalidRequestError.class);
    }

    @Test
    void recognizeEnterprise_flatList() throws Exception {
        server.enqueue(new MockResponse().setBody(
            "{\"status\":\"success\",\"result\":[{\"songs\":[{\"score\":81,\"timecode\":\"00:57\","
            + "\"artist\":\"X\",\"title\":\"Y\",\"isrc\":\"GB\",\"upc\":\"00601\"}],\"offset\":\"00:00\"}]}"));

        List<EnterpriseMatch> matches = audd.recognizeEnterprise("https://example.com/audio.mp3",
            EnterpriseOptions.builder().limit(1).build());
        assertThat(matches).hasSize(1);
        assertThat(matches.get(0).artist()).isEqualTo("X");
        assertThat(matches.get(0).isrc()).isEqualTo("GB");

        RecordedRequest req = server.takeRequest();
        assertThat(req.getBody().readUtf8()).contains("limit").contains("1");
    }

    @Test
    void recognizeEnterprise_anchorsSongsToFilePositions() throws Exception {
        server.enqueue(new MockResponse().setBody(
            "{\"status\":\"success\",\"result\":["
            + "{\"songs\":[{\"score\":81,\"artist\":\"A\",\"title\":\"B\","
            + "\"start_offset\":4200,\"end_offset\":11800}],\"offset\":\"00:01:00\"},"
            + "{\"songs\":[{\"score\":70,\"artist\":\"C\",\"title\":\"D\","
            + "\"start_offset\":1000,\"end_offset\":2000}]}]}"));

        List<EnterpriseMatch> matches = audd.recognizeEnterprise("https://example.com/audio.mp3",
            EnterpriseOptions.builder().limit(1).build());
        assertThat(matches).hasSize(2);
        // Chunk offset "00:01:00" = 60s; 60 + 4200/1000 = 64.2, 60 + 11800/1000 = 71.8.
        assertThat(matches.get(0).startSeconds()).isEqualTo(64.2);
        assertThat(matches.get(0).endSeconds()).isEqualTo(71.8);
        // Chunk with absent offset -> positions stay null.
        assertThat(matches.get(1).startSeconds()).isNull();
        assertThat(matches.get(1).endSeconds()).isNull();
    }

    @Test
    void recognizeEnterprise_givesPositionsToTheMillisecond() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"status\":\"success\",\"result\":["
            + "{\"offset\":\"00:24\",\"songs\":[{\"start_offset\":9020,\"end_offset\":9980}]}]}"));

        EnterpriseMatch match = audd.recognizeEnterprise("https://example.com/audio.mp3",
            EnterpriseOptions.builder().limit(1).build()).get(0);
        assertThat(match.startSeconds()).isEqualTo(33.02); // exactly, not 33.019999999999996
        assertThat(match.endSeconds()).isEqualTo(33.98);
    }

    @Test
    void recognizeEnterprise_withoutAnEndOffsetTheEndIsUnknown() throws Exception {
        // A match from a custom catalog can come without one. An end of 0 would be before the start.
        server.enqueue(new MockResponse().setBody("{\"status\":\"success\",\"result\":["
            + "{\"offset\":\"00:24\",\"songs\":[{\"audio_id\":7,\"start_offset\":1},"
            + "{\"audio_id\":8,\"start_offset\":1,\"end_offset\":0}]}]}"));

        List<EnterpriseMatch> matches = audd.recognizeEnterprise("https://example.com/audio.mp3",
            EnterpriseOptions.builder().limit(1).build());
        assertThat(matches).hasSize(2);
        assertThat(matches).allSatisfy(match -> {
            assertThat(match.startSeconds()).isEqualTo(24.001);
            assertThat(match.endSeconds()).isNull();
        });
    }

    @Test
    void recognizeEnterprise_defaultRequestSendsAccurateOffsets() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"status\":\"success\",\"result\":[]}"));

        audd.recognizeEnterprise("https://example.com/audio.mp3");

        RecordedRequest req = server.takeRequest();
        assertThat(req.getBody().readUtf8()).contains("accurate_offsets").contains("true");
    }

    @Test
    void close_isIdempotent() {
        audd.close();
        audd.close(); // should not throw
    }

    @Test
    void hierarchicalSubclients_areLazilyCreated() {
        assertThat(audd.streams()).isNotNull();
        assertThat(audd.streams()).isSameAs(audd.streams());
        assertThat(audd.customCatalog()).isNotNull();
        assertThat(audd.advanced()).isNotNull();
    }

    @Test
    void offsetToSeconds_parsesOffsetsOverOneHour() {
        // "01:02:03" -> 1h 2m 3s = 3723s. Regression: hours must be honoured.
        assertThat(AudD.offsetToSeconds("01:02:03")).isEqualTo(3723.0);
        assertThat(AudD.offsetToSeconds("10:00:00")).isEqualTo(36000.0);
        assertThat(AudD.offsetToSeconds("00:42")).isEqualTo(42.0);
        assertThat(AudD.offsetToSeconds("90")).isEqualTo(90.0);
        assertThat(AudD.offsetToSeconds("garbage")).isNull();
    }
}
