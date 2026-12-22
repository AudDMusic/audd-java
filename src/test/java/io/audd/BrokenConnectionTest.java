package io.audd;

import io.audd.errors.AudDConnectionError;
import io.audd.errors.AudDServerError;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.SocketPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.ExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * How often a request is sent when the server may already have received it.
 * OkHttp sends some requests a second time by itself: when a connection it had
 * kept open breaks before the answer, and after a 408, or a 503 with
 * {@code Retry-After: 0}. Whether a request is sent again is the SDK's decision,
 * so it must not do that. (Most tests send one request first, to have a
 * connection that was kept open.)
 */
class BrokenConnectionTest {
    private static final byte[] AUDIO = new byte[200_000];

    private MockWebServer server;
    private AudD audd;
    private AsyncAudD asyncAudd;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        audd = builder().build();
        asyncAudd = builder().buildAsync();
    }

    private AudD.Builder builder() {
        String base = server.url("/").toString().replaceAll("/$", "");
        return AudD.builder().apiToken("test").apiBase(base).enterpriseBase(base).backoffFactorMs(1);
    }

    /** The first request is answered; every later one is read, and then the connection is closed. */
    private void answerOnceThenBreak() {
        server.enqueue(new MockResponse().setBody("{\"status\":\"success\",\"result\":[]}"));
        for (int i = 0; i < 6; i++) {
            server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
        }
    }

    @AfterEach
    void tearDown() throws IOException {
        audd.close();
        asyncAudd.close();
        server.shutdown();
    }

    @Test
    void recognize_sendsTheFileOnce() {
        answerOnceThenBreak();
        audd.streams().list();
        assertThatThrownBy(() -> audd.recognize(AUDIO)).isInstanceOf(AudDConnectionError.class);
        assertThat(server.getRequestCount()).isEqualTo(1 + 1);
    }

    @Test
    void recognizeEnterprise_sendsTheFileOnce() {
        answerOnceThenBreak();
        EnterpriseOptions options = EnterpriseOptions.builder().limit(1).build();
        audd.recognizeEnterprise(AUDIO, options);
        assertThatThrownBy(() -> audd.recognizeEnterprise(AUDIO, options)).isInstanceOf(AudDConnectionError.class);
        assertThat(server.getRequestCount()).isEqualTo(1 + 1);
    }

    @Test
    void recognizeAsync_sendsTheFileOnce() throws Exception {
        answerOnceThenBreak();
        asyncAudd.streams().list().get();
        assertThatThrownBy(() -> asyncAudd.recognize(AUDIO).get()).isInstanceOf(ExecutionException.class);
        assertThat(server.getRequestCount()).isEqualTo(1 + 1);
    }

    @Test
    void customCatalogAdd_sendsTheFileOnce() {
        answerOnceThenBreak();
        audd.streams().list();
        assertThatThrownBy(() -> audd.customCatalog().add(1, AUDIO)).isInstanceOf(AudDConnectionError.class);
        assertThat(server.getRequestCount()).isEqualTo(1 + 1);
    }

    @Test
    void streamsDelete_isSentOnce() {
        answerOnceThenBreak();
        audd.streams().list();
        assertThatThrownBy(() -> audd.streams().delete(1)).isInstanceOf(AudDConnectionError.class);
        assertThat(server.getRequestCount()).isEqualTo(1 + 1);
    }

    @Test
    void streamsList_isSentAgain() {
        answerOnceThenBreak();
        audd.streams().list();
        assertThatThrownBy(() -> audd.streams().list()).isInstanceOf(AudDConnectionError.class);
        assertThat(server.getRequestCount()).isEqualTo(1 + 3);
    }

    @Test
    void recognize_408_isNotSentAgain() {
        for (int i = 0; i < 6; i++) server.enqueue(new MockResponse().setResponseCode(408));
        assertThatThrownBy(() -> audd.recognize(AUDIO)).isInstanceOf(AudDServerError.class);
        assertThat(server.getRequestCount()).isEqualTo(1);
    }

    @Test
    void recognize_503_withOneAttempt_sendsTheFileOnce() {
        for (int i = 0; i < 6; i++) {
            server.enqueue(new MockResponse().setResponseCode(503).setHeader("Retry-After", "0"));
        }
        try (AudD once = builder().maxRetries(1).build()) {
            assertThatThrownBy(() -> once.recognize(AUDIO)).isInstanceOf(AudDServerError.class);
        }
        assertThat(server.getRequestCount()).isEqualTo(1);
    }
}
