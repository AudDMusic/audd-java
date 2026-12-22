package io.audd.models;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.audd.errors.AudDSerializationError;
import io.audd.streams.CallbackHelpers;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StreamCallbackParseTest {
    private static final ObjectMapper M = new ObjectMapper();

    @Test
    void resultPayload_parsesAsMatch() throws Exception {
        String json = "{\"status\":\"success\",\"result\":{\"radio_id\":7,\"timestamp\":\"2020-04-13 10:31:43\","
                + "\"play_length\":111,\"results\":[{\"artist\":\"Alan Walker\",\"title\":\"Live Fast\",\"score\":100}]}}";
        JsonNode body = M.readTree(json);
        CallbackEvent event = CallbackHelpers.parseCallback(body);
        assertThat(event.isMatch()).isTrue();
        assertThat(event.isNotification()).isFalse();
        StreamCallbackMatch match = event.match().orElseThrow();
        assertThat(match.radioId()).isEqualTo(7L);
        assertThat(match.timestamp()).isEqualTo("2020-04-13 10:31:43");
        assertThat(match.playLength()).isEqualTo(111);
        assertThat(match.song()).isNotNull();
        assertThat(match.song().artist()).isEqualTo("Alan Walker");
        assertThat(match.song().title()).isEqualTo("Live Fast");
        assertThat(match.alternatives()).isEmpty();
    }

    @Test
    void resultPayload_multipleSongs_firstIsTopMatchRestAreAlternatives() throws Exception {
        String json = "{\"result\":{\"radio_id\":1,\"results\":["
                + "{\"artist\":\"A\",\"title\":\"X\",\"score\":100},"
                + "{\"artist\":\"B\",\"title\":\"X\",\"score\":90},"
                + "{\"artist\":\"C\",\"title\":\"X (remix)\",\"score\":85}"
                + "]}}";
        JsonNode body = M.readTree(json);
        CallbackEvent event = CallbackHelpers.parseCallback(body);
        StreamCallbackMatch match = event.match().orElseThrow();
        assertThat(match.song().artist()).isEqualTo("A");
        assertThat(match.alternatives()).hasSize(2);
        // alternatives may legitimately have a different artist/title from the
        // top song — variant catalog releases / near-duplicate fingerprints.
        assertThat(match.alternatives().get(0).artist()).isEqualTo("B");
        assertThat(match.alternatives().get(1).title()).isEqualTo("X (remix)");
    }

    @Test
    void songFromYourOwnCatalog_carriesItsAudioId() throws Exception {
        JsonNode body = M.readTree(
                "{\"result\":{\"results\":[{\"audio_id\":146,\"title\":\"T\"},{\"title\":\"U\"}]}}");
        StreamCallbackMatch match = CallbackHelpers.parseCallback(body).match().orElseThrow();
        assertThat(match.song().audioId()).isEqualTo(146);
        assertThat(match.song().extras()).doesNotContainKey("audio_id");
        assertThat(match.alternatives().get(0).audioId()).isNull();
    }

    @Test
    void fieldsOfTheWrongKind_areNotAnError() {
        StreamCallbackMatch match = CallbackHelpers.parseCallback(("{\"result\":{\"radio_id\":[7],\"timestamp\":{\"a\":1},"
                + "\"play_length\":[1],\"results\":[1,null,\"x\",{\"title\":\"T\",\"score\":\"85\"}]}}").getBytes(StandardCharsets.UTF_8))
                .match().orElseThrow();
        assertThat(match.song().title()).isEqualTo("T");
        assertThat(match.song().score()).isEqualTo(85);
        assertThat(match.alternatives()).isEmpty();
        StreamCallbackNotification n = CallbackHelpers.parseCallback(
                "{\"notification\":{\"radio_id\":[3],\"notification_code\":{\"a\":1}},\"time\":{\"a\":1}}".getBytes(StandardCharsets.UTF_8))
                .notification().orElseThrow();
        assertThat(n.notificationMessage()).isNull();
    }

    @Test
    void numbersThatDoNotFit_leaveOnlyTheirFieldEmpty() {
        for (String number : new String[] {"1e19", "-1e19", "1e999", "99999999999999999999", "-99999999999999999999",
                "9223372036854775808", "\"1e19\"", "\"99999999999999999999\"", "\"" + "9".repeat(2000) + "\""}) {
            StreamCallbackMatch match = matchWithEveryNumber(number);
            assertThat(match.radioId()).as(number).isNull();
            assertThat(match.playLength()).as(number).isNull();
            assertThat(match.song().title()).as(number).isEqualTo("T");
            assertThat(match.song().score()).as(number).isNull();
            assertThat(match.song().audioId()).as(number).isNull();
            StreamCallbackNotification n = notificationWithEveryNumber(number);
            assertThat(n.radioId()).as(number).isNull();
            assertThat(n.notificationCode()).as(number).isNull();
            assertThat(n.time()).as(number).isNull();
            assertThat(n.notificationMessage()).as(number).isEqualTo("can't connect");
        }
    }

    @Test
    void numbersThatOnlyFitALong_leaveIntFieldsEmpty() {
        for (String number : new String[] {"5000000000", "5e9", "\"5000000000\"", "\"5e9\""}) {
            StreamCallbackMatch match = matchWithEveryNumber(number);
            assertThat(match.radioId()).as(number).isEqualTo(5_000_000_000L);
            assertThat(match.playLength()).as(number).isNull();
            assertThat(match.song().title()).as(number).isEqualTo("T");
            assertThat(match.song().score()).as(number).isNull();
            StreamCallbackNotification n = notificationWithEveryNumber(number);
            assertThat(n.notificationCode()).as(number).isNull();
            assertThat(n.time()).as(number).isEqualTo(5_000_000_000L);
            assertThat(n.notificationMessage()).as(number).isEqualTo("can't connect");
        }
    }

    private static StreamCallbackMatch matchWithEveryNumber(String number) {
        return CallbackHelpers.parseCallback(("{\"result\":{\"radio_id\":#,\"play_length\":#,"
                + "\"results\":[{\"title\":\"T\",\"score\":#,\"audio_id\":#}]}}")
                .replace("#", number).getBytes(StandardCharsets.UTF_8)).match().orElseThrow();
    }

    private static StreamCallbackNotification notificationWithEveryNumber(String number) {
        return CallbackHelpers.parseCallback(("{\"notification\":{\"radio_id\":#,\"notification_code\":#,"
                + "\"notification_message\":\"can't connect\"},\"time\":#}")
                .replace("#", number).getBytes(StandardCharsets.UTF_8)).notification().orElseThrow();
    }

    @Test
    void bodiesThatAreNotCallbacks_throwTheSdksError() {
        for (String body : new String[] {"", "hello", "null", "7", "[]", "{}", "{\"result\":null}", "{\"result\":[]}",
                "{\"notification\":null}", "{\"notification\":[]}", "{\"notification\":\"x\"}"}) {
            assertThatThrownBy(() -> CallbackHelpers.parseCallback(body.getBytes(StandardCharsets.UTF_8)))
                    .as(body).isInstanceOf(AudDSerializationError.class);
        }
    }

    @Test
    void notificationPayload_parsesWithOuterTime() throws Exception {
        String json = "{\"status\":\"-\",\"notification\":{\"radio_id\":3,\"stream_running\":false,"
                + "\"notification_code\":650,\"notification_message\":\"oops\"},\"time\":1587939136}";
        JsonNode body = M.readTree(json);
        CallbackEvent event = CallbackHelpers.parseCallback(body);
        assertThat(event.isNotification()).isTrue();
        StreamCallbackNotification n = event.notification().orElseThrow();
        assertThat(n.radioId()).isEqualTo(3);
        assertThat(n.streamRunning()).isFalse();
        assertThat(n.notificationCode()).isEqualTo(650);
        assertThat(n.notificationMessage()).isEqualTo("oops");
        assertThat(n.time()).isEqualTo(1587939136L);
    }

    @Test
    void parseCallback_bytesOverloadWorks() {
        String json = "{\"status\":\"-\",\"notification\":{\"radio_id\":1,\"notification_code\":650,\"notification_message\":\"x\"},\"time\":1}";
        CallbackEvent event = CallbackHelpers.parseCallback(json.getBytes(StandardCharsets.UTF_8));
        assertThat(event.isNotification()).isTrue();
    }

    @Test
    void parseCallback_inputStreamOverloadWorks() {
        String json = "{\"result\":{\"radio_id\":1,\"results\":[{\"artist\":\"a\",\"title\":\"t\"}]}}";
        CallbackEvent event = CallbackHelpers.parseCallback(
            new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        assertThat(event.isMatch()).isTrue();
        assertThat(event.match().orElseThrow().song().artist()).isEqualTo("a");
    }

    @Test
    void parseCallback_invalidJson_raisesSerializationError() {
        assertThatThrownBy(() -> CallbackHelpers.parseCallback("not json".getBytes(StandardCharsets.UTF_8)))
            .isInstanceOf(AudDSerializationError.class)
            .hasMessageContaining("not valid JSON");
    }

    @Test
    void parseCallback_emptyResults_parsesAsMatchWithNullSong() throws Exception {
        JsonNode body = M.readTree("{\"result\":{\"radio_id\":1,\"play_length\":30,\"results\":[]}}");
        StreamCallbackMatch match = CallbackHelpers.parseCallback(body).match().orElseThrow();
        assertThat(match.radioId()).isEqualTo(1L);
        assertThat(match.playLength()).isEqualTo(30);
        assertThat(match.song()).isNull();
        assertThat(match.alternatives()).isEmpty();
    }

    @Test
    void parseCallback_missingResults_parsesAsMatchWithNullSong() throws Exception {
        JsonNode body = M.readTree("{\"result\":{\"radio_id\":1}}");
        StreamCallbackMatch match = CallbackHelpers.parseCallback(body).match().orElseThrow();
        assertThat(match.song()).isNull();
        assertThat(match.alternatives()).isEmpty();
    }

    @Test
    void parseCallback_resultsEntriesThatAreNotSongs_areSkipped() throws Exception {
        JsonNode body = M.readTree("{\"result\":{\"radio_id\":1,\"results\":"
            + "[null,\"junk\",{\"artist\":\"A\",\"title\":\"T\",\"score\":\"95\"},{\"artist\":\"B\"}]}}");
        StreamCallbackMatch match = CallbackHelpers.parseCallback(body).match().orElseThrow();
        assertThat(match.song().artist()).isEqualTo("A");
        assertThat(match.song().score()).isEqualTo(95);
        assertThat(match.alternatives()).hasSize(1);
        assertThat(match.alternatives().get(0).artist()).isEqualTo("B");
    }

    @Test
    void parseCallback_neitherMatchNorNotification_raisesSerializationError() throws Exception {
        JsonNode body = M.readTree("{\"status\":\"success\"}");
        assertThatThrownBy(() -> CallbackHelpers.parseCallback(body))
            .isInstanceOf(AudDSerializationError.class)
            .hasMessageContaining("neither result nor notification");
    }

    @Test
    void parseCallback_topLevelResults_treatedAsMatch() throws Exception {
        // Some longpoll envelopes put the match fields at the top level
        // without wrapping them in a `result` object.
        JsonNode body = M.readTree(
            "{\"radio_id\":1,\"timestamp\":\"2020-04-13 10:31:43\",\"results\":[{\"artist\":\"a\",\"title\":\"t\"}]}");
        CallbackEvent event = CallbackHelpers.parseCallback(body);
        assertThat(event.isMatch()).isTrue();
        assertThat(event.match().orElseThrow().song().title()).isEqualTo("t");
    }
}
