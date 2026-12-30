package io.audd.streams;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.audd.AsyncAudD;
import io.audd.AudD;
import io.audd.AudDEvent;
import io.audd.errors.AudDApiError;
import io.audd.errors.AudDAuthenticationError;
import io.audd.errors.AudDConnectionError;
import io.audd.errors.AudDInvalidRequestError;
import io.audd.errors.AudDSerializationError;
import io.audd.errors.AudDServerError;
import io.audd.errors.AudDSubscriptionError;
import io.audd.models.StreamCallbackMatch;
import io.audd.models.StreamCallbackSong;
import io.audd.models.StreamPlay;
import io.audd.models.StreamPlaysPage;
import io.audd.models.StreamReportFile;
import io.audd.models.StreamReportRow;
import okhttp3.MediaType;
import okhttp3.MultipartReader;
import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Buffer;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import static java.time.temporal.ChronoUnit.DAYS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Stored plays and airplay reports: {@code plays}, {@code playsPage},
 * {@code report} and {@code reportFile} of the blocking and the async client.
 */
class StreamPlaysTest {
    private static final Instant START = Instant.parse("2026-12-20T00:00:00Z");
    private static final Instant NEXT_DAY = START.plus(1, DAYS);
    private static final long START_S = 1_797_724_800L;
    private static final long DAY_S = 86_400L;

    private static final String FIRST_ID = "pl_47960ecf3bd0259a";
    private static final String FIRST = json("{'play_id': 'pl_47960ecf3bd0259a', 'start_time': 1797762703,"
        + " 'radio_id': 7, 'timestamp': '2026-12-20 10:31:43', 'play_length': 111, 'results': ["
        + "{'score': 100, 'artist': 'Alan Walker, A$AP Rocky', 'title': 'Live Fast (PUBGM)', 'album': 'Live Fast (PUBGM)',"
        + " 'release_date': '2019-07-25', 'label': 'MER Recordings', 'timecode': '00:42',"
        + " 'song_link': 'https://lis.tn/LiveFastPUBGM'},"
        + "{'score': 80, 'artist': 'Somebody Else', 'title': 'Live Fast (Cover)', 'timecode': '00:42'}]}");
    private static final String SECOND_ID = "pl_1c05a7e2f4b8d913";
    private static final String SECOND = json("{'play_id': 'pl_1c05a7e2f4b8d913', 'start_time': 1797762962,"
        + " 'radio_id': 8, 'timestamp': '2026-12-20 10:36:02', 'play_length': null, 'results': ["
        + "{'score': 87, 'artist': 'Alan Walker, A$AP Rocky', 'title': 'Live Fast (PUBGM)', 'album': 'Live Fast (PUBGM)',"
        + " 'release_date': '2019-07-25', 'label': 'MER Recordings', 'timecode': '00:09',"
        + " 'song_link': 'https://lis.tn/LiveFastPUBGM', 'isrc': 'NOG841903010', 'upc': '886447859193'}]}");
    private static final String THIRD_ID = "pl_5e21bb07c96f3a48";
    private static final String THIRD = json("{'play_id': 'pl_5e21bb07c96f3a48', 'start_time': 1797763215,"
        + " 'radio_id': 7, 'timestamp': '2026-12-20 10:40:15', 'play_length': 187,"
        + " 'results': [{'score': 100, 'timecode': '00:31', 'audio_id': 146}]}");

    private static final String ROWS = "{'rows': ["
        + "{'radio_id': 7, 'date': '2026-12-20', 'artist': 'Alan Walker, A$AP Rocky', 'title': 'Live Fast (PUBGM)',"
        + " 'album': 'Live Fast (PUBGM)', 'label': 'MER Recordings', 'isrc': '', 'upc': '', 'plays': 14, 'play_length': 1554},"
        + "{'radio_id': 7, 'date': '2026-12-20', 'artist': '', 'title': '', 'album': '', 'label': '', 'isrc': '', 'upc': '',"
        + " 'audio_id': 146, 'plays': 2, 'play_length': 374},"
        + "{'radio_id': 8, 'date': '2026-12-20', 'artist': 'Alan Walker, A$AP Rocky', 'title': 'Live Fast (PUBGM)',"
        + " 'album': 'Live Fast (PUBGM)', 'label': 'MER Recordings', 'isrc': 'NOG841903010', 'upc': '886447859193',"
        + " 'plays': 3, 'play_length': 0}]}";

    private static final byte[] CSV = ("radio_id,date,artist,title,album,label,isrc,upc,audio_id,plays,play_length\r\n"
        + "7,2026-12-20,Bj\u00f6rk,\"Army of Me, live\",,,,,,14,1554\r\n").getBytes(StandardCharsets.UTF_8);
    private static final byte[] XLSX = {'P', 'K', 3, 4, (byte) 0xff, 0, '\r', '\n'}; // not a text in any encoding
    private static final String XLSX_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    /** What the server answers, one after another. */
    private final Queue<MockResponse> answers = new ConcurrentLinkedQueue<>();
    /** The form fields of every request, without the api_token. */
    private final List<Map<String, String>> asked = new CopyOnWriteArrayList<>();
    private final List<String> tokens = new CopyOnWriteArrayList<>();
    private final List<String> requestLines = new CopyOnWriteArrayList<>();
    private final Deque<AutoCloseable> toClose = new ArrayDeque<>();
    private MockWebServer server;

    /** Runs a test once with the blocking client and once with the async one. */
    @Retention(RetentionPolicy.RUNTIME)
    @ParameterizedTest(name = "async = {0}")
    @ValueSource(booleans = {false, true})
    private @interface BothClients {}

    @BeforeEach
    void setUp() throws Exception {
        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest request) {
                Map<String, String> fields = formFields(request);
                tokens.add(fields.remove("api_token"));
                requestLines.add(request.getMethod() + " " + request.getPath());
                asked.add(fields);
                MockResponse answer = answers.poll();
                return answer != null ? answer : new MockResponse().setResponseCode(404).setBody("not expected");
            }
        });
        server.start();
    }

    @AfterEach
    void tearDown() throws Exception {
        for (AutoCloseable client : toClose) client.close();
        server.shutdown();
    }

    // --- One page of plays ---

    @BothClients
    void playsPage_returnsTypedPlays(boolean async) {
        answer(page("'abc'", FIRST, SECOND, THIRD));
        StreamPlaysPage page = api(async).playsPage(PlaysPageOptions.builder()
            .radioIds(7, 8).from(START).to(NEXT_DAY).order("desc").limit(3).build());

        assertThat(requestLines).containsExactly("POST /getStreamPlays/");
        assertThat(asked).containsExactly(Map.of("radio_id", "7,8", "from_time", "1797724800",
            "to_time", "1797811200", "order", "desc", "limit", "3"));
        assertThat(tokens).containsExactly("test");
        assertThat(page.nextCursor()).isEqualTo("abc");
        assertThat(page.extras()).isEmpty();
        assertThat(page.plays()).hasSize(3);

        StreamPlay first = page.plays().get(0);
        assertThat(first.playId()).isEqualTo(FIRST_ID);
        assertThat(first.startTime()).isEqualTo(1_797_762_703L);
        assertThat(first.radioId()).isEqualTo(7L);
        assertThat(first.timestamp()).isEqualTo("2026-12-20 10:31:43");
        assertThat(first.playLength()).isEqualTo(111);
        assertThat(first.song().artist()).isEqualTo("Alan Walker, A$AP Rocky");
        assertThat(first.song().title()).isEqualTo("Live Fast (PUBGM)");
        assertThat(first.song().releaseDate()).isEqualTo("2019-07-25");
        assertThat(first.song().songLink()).isEqualTo("https://lis.tn/LiveFastPUBGM");
        assertThat(first.alternatives()).extracting(StreamCallbackSong::title).containsExactly("Live Fast (Cover)");
        assertThat(first.extras()).as("only what has no field of its own").isEmpty();
        assertThat(first.rawResponse()).isEqualTo(tree(FIRST));

        StreamPlay second = page.plays().get(1);
        assertThat(second.playLength()).isNull();
        assertThat(second.song().isrc()).isEqualTo("NOG841903010");
        assertThat(second.song().upc()).isEqualTo("886447859193");
        assertThat(second.alternatives()).isEmpty();

        StreamPlay third = page.plays().get(2);
        assertThat(third.song().audioId()).isEqualTo(146);
        assertThat(third.song().artist()).isNull();
    }

    @BothClients
    void playsPage_sendsOnlyWhatWasGiven(boolean async) {
        answer(page("null"), page("''"), success("{}"));
        StreamPlaysPage page = api(async).playsPage(PlaysPageOptions.defaults());
        assertThat(page.plays()).isEmpty();
        assertThat(page.nextCursor()).isNull();
        assertThat(api(async).playsPage(null).nextCursor()).as("an empty cursor isn't one").isNull();
        assertThat(api(async).playsPage(PlaysPageOptions.builder().cursor("abc").build()).nextCursor()).isNull();
        assertThat(asked).containsExactly(Map.of(), Map.of(), Map.of("cursor", "abc"));
    }

    @BothClients
    void playsPage_toleratesWrongTypes(boolean async) {
        String odd = json("{'play_id': 5, 'start_time': '1797762703', 'radio_id': '7', 'timestamp': 1,"
            + " 'play_length': 'long', 'results': ['no song', {'score': '87', 'artist': 50, 'title': ['x', 'y'],"
            + " 'spotify': [1, 2], 'album': 'A'}], 'new_field': {'a': 1}}");
        answer(success("{'plays': ['no play', null, " + odd + ", {'play_id': 'pl_1'}, [], " + FIRST + "],"
            + " 'next_cursor': 5, 'total': 3}"));
        StreamPlaysPage page = api(async).playsPage(null);
        assertThat(page.nextCursor()).isEqualTo("5");
        assertThat(page.extras()).isEqualTo(Map.of("total", 3));
        assertThat(page.rawResponse().path("total").asInt()).isEqualTo(3);
        assertThat(page.plays()).as("what isn't an object is skipped")
            .extracting(StreamPlay::playId).containsExactly("5", "pl_1", FIRST_ID);

        StreamPlay first = page.plays().get(0);
        assertThat(first.startTime()).isEqualTo(1_797_762_703L);
        assertThat(first.radioId()).isEqualTo(7L);
        assertThat(first.timestamp()).isEqualTo("1");
        assertThat(first.playLength()).isNull();
        assertThat(first.song().score()).isEqualTo(87);
        assertThat(first.song().artist()).isEqualTo("50");
        assertThat(first.song().title()).isNull();
        assertThat(first.song().spotify()).isNull();
        assertThat(first.song().album()).isEqualTo("A");
        assertThat(first.alternatives()).isEmpty();
        assertThat(first.extras()).isEqualTo(Map.of("new_field", Map.of("a", 1)));

        StreamPlay withoutSong = page.plays().get(1);
        assertThat(withoutSong.song()).isNotNull();
        assertThat(withoutSong.song().title()).isNull();
        assertThat(withoutSong.alternatives()).isEmpty();
        assertThat(withoutSong.startTime()).isNull();

        for (String result : List.of("{'plays': 'none', 'next_cursor': {}}", "{'plays': {'a': " + FIRST + "}}",
                "null", "['x']", "'x'", "7")) {
            answer(success(result));
            page = api(async).playsPage(null);
            assertThat(page.plays()).as(result).isEmpty();
            assertThat(page.nextCursor()).as(result).isNull();
        }
    }

    @BothClients
    void playsPage_errors(boolean async) {
        String tooLong = "Getting stream plays failed: from `from_time` to `to_time` can be at most 93 days.";
        answer(failure(612, tooLong));
        assertThatThrownBy(() -> api(async).playsPage(null))
            .isInstanceOfSatisfying(AudDInvalidRequestError.class, e -> {
                assertThat(e.errorCode()).isEqualTo(612);
                assertThat(e.serverMessage()).isEqualTo(tooLong);
            });
        answer(failure(904, "Getting stream plays failed: getStreamPlays is not available with your api_token."),
            file("text/html", "<html>Sign in to this network</html>".getBytes(StandardCharsets.UTF_8)),
            file("text/html", "<html>502</html>".getBytes(StandardCharsets.UTF_8)).setResponseCode(502));
        for (Class<?> error : List.of(AudDSubscriptionError.class, AudDSerializationError.class, AudDServerError.class)) {
            assertThatThrownBy(() -> api(async).playsPage(null)).isInstanceOf(error);
        }
    }

    // --- Times and streams ---

    @Test
    void times_areSentAsWholeSeconds_roundedDown() {
        PlaysPageOptions berlin = PlaysPageOptions.builder()
            .from(ZonedDateTime.of(2026, 12, 20, 1, 0, 0, 0, ZoneId.of("Europe/Berlin")).toInstant())
            .to(Instant.parse("2026-12-20T23:59:59.999999999Z")).build();
        PlaysPageOptions before1970 = PlaysPageOptions.builder()
            .from(Instant.ofEpochMilli(-1500)).to(Instant.EPOCH).build();
        answer(page("null"), page("null"));
        api(false).playsPage(berlin);
        api(false).playsPage(before1970);
        assertThat(asked).containsExactly(Map.of("from_time", "1797724800", "to_time", "1797811199"),
            Map.of("from_time", "-2", "to_time", "0"));
    }

    @Test
    void radioIds_canBeNumbersOrACollection_andAreCopied() {
        long[] array = {7, 5_000_000_000L};
        List<Integer> list = new ArrayList<>(List.of(7, 8)); // as streams().list() has them
        PlaysOptions plays = PlaysOptions.builder().radioIds(array).build();
        PlaysOptions playsOfList = PlaysOptions.builder().radioIds(list).build();
        PlaysPageOptions page = PlaysPageOptions.builder().radioIds(array).build();
        PlaysPageOptions pageOfList = PlaysPageOptions.builder().radioIds(list).build();
        ReportOptions report = ReportOptions.builder(START, NEXT_DAY).radioIds(array).build();
        ReportOptions reportOfList = ReportOptions.builder(START, NEXT_DAY).radioIds(list).build();
        array[0] = 9;
        list.clear();

        answer(page("null"), page("null"), page("null"), page("null"), success(ROWS), success(ROWS));
        try (Api api = api(false)) {
            api.plays(plays);
            api.plays(playsOfList);
            api.playsPage(page);
            api.playsPage(pageOfList);
            api.report(report);
            api.report(reportOfList);
        }
        assertThat(asked).extracting(fields -> fields.get("radio_id")).containsExactly(
            "7,5000000000", "7,8", "7,5000000000", "7,8", "7,5000000000", "7,8");
        assertThat(PlaysOptions.builder().radioIds(7).build().radioIds()).containsExactly(7L);
        assertThat(PlaysOptions.builder().radioIds(Set.of(8L)).build().radioIds()).containsExactly(8L);
    }

    @Test
    void anEmptyListOfStreams_isRefused() {
        for (ThrowingCallable empty : List.<ThrowingCallable>of(
                () -> PlaysOptions.builder().radioIds(),
                () -> PlaysOptions.builder().radioIds(List.of()),
                () -> PlaysPageOptions.builder().radioIds(),
                () -> PlaysPageOptions.builder().radioIds(List.of()),
                () -> ReportOptions.builder(START, NEXT_DAY).radioIds(),
                () -> ReportOptions.builder(START, NEXT_DAY).radioIds(List.of()))) {
            assertThatThrownBy(empty).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("radioIds is empty");
        }
    }

    @BothClients
    void plays_refusesARangeThatCannotBeRight(boolean async) {
        List<PlaysOptions> ranges = List.of(
            PlaysOptions.builder().from(START).to(Instant.ofEpochSecond(START.toEpochMilli())).build(),
            PlaysOptions.builder().from(START).to(START.plus(36_525, DAYS).plusSeconds(1)).build(),
            PlaysOptions.builder().from(Instant.EPOCH.minus(200 * 365, DAYS)).build());
        try (Api api = api(async)) {
            for (PlaysOptions range : ranges) {
                assertThatThrownBy(() -> api.startPlays(range, play -> {}))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("more than 100 years").hasMessageContaining("until now, leave out to");
            }
        }
        assertThat(asked).isEmpty();
        // 100 years are allowed: nothing is refused, and nothing is sent either before the first play is read.
        api(false).startPlays(PlaysOptions.builder().from(START).to(START.plus(36_525, DAYS)).build(), null);
        assertThat(asked).isEmpty();
    }

    @BothClients
    void reports_needBothTimes_andAFormat(boolean async) {
        assertThatThrownBy(() -> ReportOptions.builder(null, NEXT_DAY))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("from and to");
        assertThatThrownBy(() -> ReportOptions.builder(START, null))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("from and to");
        ReportOptions report = ReportOptions.builder(START, NEXT_DAY).build();
        assertThatThrownBy(() -> api(async).reportFile(report, null))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("csv");
        assertThat(asked).isEmpty();
    }

    @BothClients
    void extraParameters_areSentWithEveryRequest_andTypedOnesWin(boolean async) {
        Map<String, String> extra = new HashMap<>(Map.of("new", "1", "radio_id", "9", "limit", "5"));
        PlaysOptions plays = PlaysOptions.builder().radioIds(7).extraParameters(extra).build();
        PlaysPageOptions page = PlaysPageOptions.builder().cursor("abc").extraParameters(extra).build();
        ReportOptions report = ReportOptions.builder(START, NEXT_DAY).groupBy("song").extraParameters(extra).build();
        extra.put("new", "2"); // the options have a copy

        answer(page("'one'", FIRST), page("'two'"), page("null", SECOND), page("null"), success(ROWS), file("text/csv", CSV));
        try (Api api = api(async)) {
            assertThat(api.plays(plays)).hasSize(2);
            api.playsPage(page);
            api.report(report);
            api.reportFile(report, "csv");
        }
        assertThat(asked).containsExactly(
            Map.of("new", "1", "radio_id", "7", "order", "asc", "limit", "100"),
            Map.of("new", "1", "cursor", "one", "limit", "100"),
            Map.of("new", "1", "cursor", "two", "limit", "100"),
            Map.of("new", "1", "radio_id", "9", "limit", "5", "cursor", "abc"),
            Map.of("new", "1", "radio_id", "9", "limit", "5", "from_time", "1797724800", "to_time", "1797811200",
                "group_by", "song"),
            Map.of("new", "1", "radio_id", "9", "limit", "5", "from_time", "1797724800", "to_time", "1797811200",
                "group_by", "song", "format", "csv"));
        assertThat(List.of(plays.extraParameters(), page.extraParameters(), report.extraParameters()))
            .containsOnly(Map.of("new", "1", "radio_id", "9", "limit", "5"));
    }

    @BothClients
    void plays_sendsNothingNextToACursorThatItStandsFor(boolean async) {
        answer(page("'one'", FIRST), page("null", SECOND));
        api(async).plays(PlaysOptions.builder().extraParameters(
            Map.of("new", "1", "radio_id", "9", "from_time", "5", "to_time", "6", "order", "desc")).build());
        assertThat(asked).containsExactly(
            Map.of("new", "1", "radio_id", "9", "from_time", "5", "to_time", "6", "order", "asc", "limit", "100"),
            Map.of("new", "1", "cursor", "one", "limit", "100"));
    }

    // --- All the plays ---

    @Test
    void plays_requestsAPageWhenItIsNeeded() {
        answer(page("'one'", FIRST, SECOND), page("'two'"), page("null", THIRD));
        Iterator<StreamPlay> plays = blocking().streams().plays(PlaysOptions.builder()
            .radioIds(7).from(START).to(NEXT_DAY).pageSize(2).build()).iterator();
        assertThat(asked).as("nothing is sent before the first play is read").isEmpty();

        assertThat(plays.next().playId()).isEqualTo(FIRST_ID);
        assertThat(plays.next().playId()).isEqualTo(SECOND_ID);
        assertThat(asked).hasSize(1);
        assertThat(plays.hasNext()).as("an empty page with a cursor isn't the end").isTrue();
        assertThat(plays.hasNext()).as("asking again changes nothing").isTrue();
        assertThat(plays.next().playId()).isEqualTo(THIRD_ID);
        assertThat(plays.hasNext()).isFalse();
        assertThatThrownBy(plays::next).isInstanceOf(NoSuchElementException.class);
        assertThat(asked).containsExactly(
            Map.of("radio_id", "7", "from_time", "1797724800", "to_time", "1797811200", "order", "asc", "limit", "2"),
            Map.of("cursor", "one", "limit", "2"),
            Map.of("cursor", "two", "limit", "2"));
    }

    @Test
    void asyncPlays_requestsAPageAfterTheConsumerHadTheOneBefore() {
        answer(page("'one'", FIRST, SECOND), page("'two'"), page("null", THIRD));
        List<String> seen = new CopyOnWriteArrayList<>();
        await(async().streams().plays(PlaysOptions.builder().radioIds(7).from(START).to(NEXT_DAY).pageSize(2).build(), play -> {
            if (play.playId().equals(SECOND_ID)) sleep(100); // enough time for a request that comes too early
            seen.add(asked.size() + " " + play.playId());
        }));
        assertThat(seen).containsExactly("1 " + FIRST_ID, "1 " + SECOND_ID, "3 " + THIRD_ID);
        assertThat(asked).containsExactly(
            Map.of("radio_id", "7", "from_time", "1797724800", "to_time", "1797811200", "order", "asc", "limit", "2"),
            Map.of("cursor", "one", "limit", "2"),
            Map.of("cursor", "two", "limit", "2"));
    }

    @Test
    void plays_withoutTimes_leavesThemToTheApi() {
        answer(page("null", FIRST), page("null", FIRST), page("null", FIRST), page("''", FIRST),
            success("{'plays': [" + FIRST + "]}"));
        assertThat(ids(blocking().streams().plays())).containsExactly(FIRST_ID);
        assertThat(ids(blocking().streams().plays(null))).containsExactly(FIRST_ID);
        List<StreamPlay> plays = new CopyOnWriteArrayList<>();
        await(async().streams().plays(plays::add));
        await(async().streams().plays(null, plays::add));
        assertThat(ids(plays)).containsExactly(FIRST_ID, FIRST_ID);
        assertThat(ids(blocking().streams().plays(PlaysOptions.builder().to(START).order("desc").build())))
            .containsExactly(FIRST_ID);
        Map<String, String> last24Hours = Map.of("order", "asc", "limit", "100");
        assertThat(asked).containsExactly(last24Hours, last24Hours, last24Hours, last24Hours,
            Map.of("to_time", "1797724800", "order", "desc", "limit", "100"));
    }

    @Test
    void plays_startsAgainWithEveryLoop() {
        answer(page("'one'", FIRST), page("null", SECOND), page("null", THIRD));
        Iterable<StreamPlay> plays = blocking().streams().plays();
        assertThat(ids(plays)).containsExactly(FIRST_ID, SECOND_ID);
        assertThat(ids(plays)).containsExactly(THIRD_ID);
        assertThat(asked).hasSize(3);
        assertThat(asked.get(2)).isEqualTo(asked.get(0));
    }

    @BothClients
    void plays_splitsALongRange(boolean async) {
        for (String order : List.of("asc", "desc")) {
            asked.clear();
            answer(page("null", FIRST), page("'more'"), page("null"), page("null"), page("null"), page("null", SECOND));
            List<StreamPlay> plays = api(async).plays(PlaysOptions.builder()
                .radioIds(7, 8).from(START).to(START.plus(400, DAYS).plusSeconds(5)).order(order).pageSize(10)
                .extraParameters(Map.of("new", "1")).build());
            assertThat(ids(plays)).as("a part without plays isn't the end").containsExactly(FIRST_ID, SECOND_ID);

            // 0 to 90 days, 90 to 180, ... and the last part from 360 to 400 days and 5 seconds.
            List<Map<String, String>> expected = new ArrayList<>();
            for (int day = 0; day < 400; day += 90) {
                long end = day == 360 ? 400 * DAY_S + 5 : (day + 90) * DAY_S;
                expected.add(Map.of("radio_id", "7,8", "from_time", String.valueOf(START_S + day * DAY_S),
                    "to_time", String.valueOf(START_S + end), "order", order, "limit", "10", "new", "1"));
            }
            if (order.equals("desc")) Collections.reverse(expected);
            expected.add(2, Map.of("cursor", "more", "limit", "10", "new", "1"));
            assertThat(asked).as(order).isEqualTo(expected);
        }
    }

    @Test
    void plays_splitsOnlyWhatIsTooLong() {
        Map<Long, Integer> parts = new LinkedHashMap<>();
        parts.put(-5L, 1);
        parts.put(90 * DAY_S + 5, 1);
        parts.put(91 * DAY_S, 1);
        parts.put(91 * DAY_S + 1, 2);
        parts.put(180 * DAY_S + 5, 2);
        parts.put(181 * DAY_S, 2);
        parts.put(181 * DAY_S + 1, 3);
        parts.forEach((length, count) -> {
            Instant end = START.plusSeconds(length);
            // Until now, and until a time that the caller gave (then the clock doesn't matter).
            PlaysOptions untilNow = PlaysOptions.builder().from(START).build();
            PlaysOptions untilEnd = PlaysOptions.builder().from(START).to(end).build();
            List<Map<String, String>> open = new ArrayList<>(StreamHistory.playsRequests(untilNow, end));
            List<Map<String, String>> closed = new ArrayList<>(StreamHistory.playsRequests(untilEnd, START.plus(1000, DAYS)));
            assertThat(open).as("%d seconds", length).hasSize(count);
            assertThat(closed).as("%d seconds", length).hasSize(count);
            assertThat(open.get(count - 1).get("to_time")).as("the API knows when it's now").isNull();
            assertThat(closed.get(count - 1).get("to_time")).isEqualTo(String.valueOf(START_S + length));
            assertThat(closed.get(0).get("from_time")).isEqualTo("1797724800");
            for (int i = 1; i < count; i++) {
                assertThat(open.get(i).get("from_time")).isEqualTo(open.get(i - 1).get("to_time"));
                assertThat(closed.get(i).get("from_time")).isEqualTo(closed.get(i - 1).get("to_time"));
            }
        });
    }

    @BothClients
    void plays_fromLongAgoUntilNow(boolean async) {
        // The last request must not ask for the last 5 seconds only: with a clock that is a bit
        // fast here, they'd be in the server's future, and it refuses such a range.
        Instant from = Instant.now().minus(180, DAYS).minusSeconds(5);
        String start = String.valueOf(from.getEpochSecond());
        String border = String.valueOf(from.getEpochSecond() + 90 * DAY_S);
        for (String order : List.of("asc", "desc")) {
            asked.clear();
            answer(page("null"), page("null"));
            api(async).plays(PlaysOptions.builder().from(from).order(order).build());
            List<Map<String, String>> expected = new ArrayList<>(List.of(
                Map.of("from_time", start, "to_time", border, "order", order, "limit", "100"),
                Map.of("from_time", border, "order", order, "limit", "100")));
            if (order.equals("desc")) Collections.reverse(expected);
            assertThat(asked).isEqualTo(expected);
        }
    }

    @BothClients
    void plays_stopsAtAnError(boolean async) {
        // Two more parts of the range would follow, and more pages of this one.
        PlaysOptions longRange = PlaysOptions.builder().from(START).to(START.plus(270, DAYS)).build();
        answer(page("'one'", FIRST), failure(900, "the token isn't active"));
        List<StreamPlay> plays = new CopyOnWriteArrayList<>();
        assertThatThrownBy(() -> api(async).plays(longRange, plays::add)).isInstanceOf(AudDAuthenticationError.class);
        assertThat(ids(plays)).containsExactly(FIRST_ID);
        assertThat(asked).hasSize(2);
    }

    @Test
    void plays_isAtItsEndAfterAnError() {
        PlaysOptions longRange = PlaysOptions.builder().from(START).to(START.plus(270, DAYS)).build();
        answer(failure(900, "the token isn't active"), page("null", FIRST));
        Iterator<StreamPlay> plays = blocking().streams().plays(longRange).iterator();
        assertThatThrownBy(plays::next).isInstanceOf(AudDAuthenticationError.class);
        assertThat(plays.hasNext()).isFalse();
        assertThatThrownBy(plays::next).isInstanceOf(NoSuchElementException.class);
        assertThat(asked).hasSize(1);
    }

    @Test
    void plays_usesTheCurrentToken() {
        answer(page("'one'", FIRST), page("null", SECOND), page("'one'", FIRST), page("null", SECOND));
        AudD audd = blocking();
        for (StreamPlay play : audd.streams().plays()) audd.setApiToken("after " + play.radioId());
        AsyncAudD async = async();
        await(async.streams().plays(play -> async.setApiToken("after " + play.radioId())));
        assertThat(tokens).containsExactly("test", "after 7", "test", "after 7");
    }

    @Test
    void asyncPlays_stopsWhenTheConsumerThrows() throws Exception {
        answer(page("'one'", FIRST, SECOND), page("null", THIRD));
        List<StreamPlay> plays = new CopyOnWriteArrayList<>();
        CompletableFuture<Void> done = async().streams().plays(play -> {
            plays.add(play);
            throw new IllegalStateException("the disk is full");
        });
        assertThatThrownBy(() -> await(done)).isInstanceOf(IllegalStateException.class).hasMessage("the disk is full");
        assertOnlyOneRequest();
        assertThat(ids(plays)).containsExactly(FIRST_ID);
    }

    @Test
    void asyncPlays_needsAConsumer() throws Exception {
        assertThatThrownBy(() -> async().streams().plays(null)).isInstanceOf(NullPointerException.class);
        assertThat(server.takeRequest(200, TimeUnit.MILLISECONDS)).isNull();
    }

    @Test
    void asyncPlays_canBeCancelled() throws Exception {
        // By the first play of a page, by the last one, and while a request is on its way.
        for (String[] firstPage : new String[][] {{FIRST, SECOND}, {FIRST}, {}}) {
            answers.clear();
            answer(page("'one'", firstPage).setHeadersDelay(100, TimeUnit.MILLISECONDS), page("null", THIRD));
            List<StreamPlay> plays = new CopyOnWriteArrayList<>();
            CompletableFuture<CompletableFuture<Void>> started = new CompletableFuture<>();
            CompletableFuture<Void> done = async().streams().plays(play -> {
                plays.add(play);
                started.join().cancel(true);
            });
            started.complete(done);
            if (firstPage.length == 0) done.cancel(true);
            assertThatThrownBy(() -> await(done)).isInstanceOf(CancellationException.class);
            assertOnlyOneRequest();
            assertThat(plays).hasSize(Math.min(firstPage.length, 1));
        }
    }

    @Test
    void codeForACallbackMatch_worksWithAPlay() {
        answer(page("null", FIRST), page("null", FIRST));
        List<String> titles = new CopyOnWriteArrayList<>();
        Consumer<StreamCallbackMatch> onMatch = match -> titles.add(match.song().title());
        for (StreamPlay play : blocking().streams().plays()) onMatch.accept(play);
        await(async().streams().plays(onMatch));
        assertThat(titles).containsExactly("Live Fast (PUBGM)", "Live Fast (PUBGM)");
    }

    // --- The report ---

    @BothClients
    void report_returnsTypedRows(boolean async) {
        answer(success(ROWS));
        List<StreamReportRow> rows = api(async).report(ReportOptions.builder(START, NEXT_DAY)
            .radioIds(7, 8).groupBy("stream,song,day").timezone("Europe/Berlin").build());

        assertThat(requestLines).containsExactly("POST /getStreamReport/");
        assertThat(asked).containsExactly(Map.of("from_time", "1797724800", "to_time", "1797811200",
            "radio_id", "7,8", "group_by", "stream,song,day", "timezone", "Europe/Berlin"));
        assertThat(rows).hasSize(3);
        StreamReportRow first = rows.get(0);
        assertThat(first.radioId()).isEqualTo(7L);
        assertThat(first.date()).isEqualTo("2026-12-20");
        assertThat(first.artist()).isEqualTo("Alan Walker, A$AP Rocky");
        assertThat(first.title()).isEqualTo("Live Fast (PUBGM)");
        assertThat(first.album()).isEqualTo("Live Fast (PUBGM)");
        assertThat(first.label()).isEqualTo("MER Recordings");
        assertThat(first.isrc()).isEmpty();
        assertThat(first.upc()).isEmpty();
        assertThat(first.audioId()).isNull();
        assertThat(first.plays()).isEqualTo(14);
        assertThat(first.playLength()).isEqualTo(1554);
        assertThat(first.extras()).isEmpty();
        assertThat(first.rawResponse()).isEqualTo(tree(json(ROWS)).path("rows").path(0));
        assertThat(rows.get(1).audioId()).isEqualTo(146);
        assertThat(rows.get(1).artist()).isEmpty();
        assertThat(rows.get(2).isrc()).isEqualTo("NOG841903010");
        assertThat(rows.get(2).upc()).isEqualTo("886447859193");
    }

    @BothClients
    void report_toleratesWrongTypes_andSendsOnlyWhatWasGiven(boolean async) {
        ReportOptions options = ReportOptions.builder(START, NEXT_DAY).build();
        answer(success("{'rows': ["
            + "{'artist': 'A', 'upc': 886447859193, 'plays': '3', 'play_length': 7948800000, 'new_field': 1},"
            + "'no row', null, ['x'], {},"
            + "{'artist': null, 'title': ['x', 'y'], 'album': {}, 'label': null, 'isrc': [], 'upc': {},"
            + " 'plays': null, 'play_length': 'long', 'audio_id': 'x', 'radio_id': [], 'date': {}},"
            + "{'plays': {}, 'play_length': [1]}]}"));
        List<StreamReportRow> rows = api(async).report(options);
        assertThat(asked).containsExactly(Map.of("from_time", "1797724800", "to_time", "1797811200"));
        assertThat(rows).as("what isn't an object is skipped").hasSize(4);
        assertThat(rows.get(0).artist()).isEqualTo("A");
        assertThat(rows.get(0).upc()).isEqualTo("886447859193");
        assertThat(rows.get(0).plays()).isEqualTo(3);
        assertThat(rows.get(0).playLength()).as("a sum can be larger than an int").isEqualTo(7_948_800_000L);
        assertThat(rows.get(0).extras()).isEqualTo(Map.of("new_field", 1));
        for (StreamReportRow row : rows.subList(1, 4)) {
            assertThat(List.of(row.artist(), row.title(), row.album(), row.label(), row.isrc(), row.upc())).containsOnly("");
            assertThat(row.plays()).isZero();
            assertThat(row.playLength()).isZero();
            assertThat(row.radioId()).isNull();
            assertThat(row.date()).isNull();
            assertThat(row.audioId()).isNull();
        }
        for (String result : List.of("{'rows': []}", "{}", "{'rows': {'a': {}}}", "null", "[]", "'x'")) {
            answer(success(result));
            assertThat(api(async).report(options)).as(result).isEmpty();
        }
    }

    @BothClients
    void report_errors(boolean async) {
        ReportOptions options = ReportOptions.builder(Instant.EPOCH, START).build();
        answer(failure(612, "at most 93 days"), new MockResponse().setResponseCode(404).setBody("<html>404</html>"));
        assertThatThrownBy(() -> api(async).report(options)).isInstanceOf(AudDInvalidRequestError.class);
        assertThatThrownBy(() -> api(async).report(options)).isInstanceOf(AudDServerError.class);
    }

    @BothClients
    void reportFile_returnsTheFile(boolean async) {
        answer(file("text/csv; charset=utf-8", CSV)
                .setHeader("Content-Disposition", "attachment; filename=\"audd-airplay-20261220-20261220.csv\""),
            file(XLSX_TYPE, XLSX));
        StreamReportFile csv = api(async).reportFile(ReportOptions.builder(START, NEXT_DAY).build(), "csv");
        assertThat(csv.filename()).isEqualTo("audd-airplay-20261220-20261220.csv");
        assertThat(csv.content()).isEqualTo(CSV);
        StreamReportFile xlsx = api(async).reportFile(ReportOptions.builder(START, NEXT_DAY)
            .radioIds(7).groupBy("song").timezone("UTC").build(), "xlsx");
        assertThat(xlsx.filename()).isEqualTo("audd-airplay.xlsx");
        assertThat(xlsx.content()).isEqualTo(XLSX);
        assertThat(requestLines).containsOnly("POST /getStreamReport/");
        assertThat(asked).containsExactly(
            Map.of("from_time", "1797724800", "to_time", "1797811200", "format", "csv"),
            Map.of("from_time", "1797724800", "to_time", "1797811200", "format", "xlsx",
                "radio_id", "7", "group_by", "song", "timezone", "UTC"));
    }

    @Test
    void reportFile_theNameHasNoFolder() {
        Map<String, String> names = new LinkedHashMap<>();
        names.put("attachment; filename=plain.csv", "plain.csv");
        names.put("attachment; filename=\"with a space.csv\"; size=5", "with a space.csv");
        names.put("attachment; filename=\"../../etc/name.csv\"", "name.csv");
        names.put("attachment; filename=\"C:\\reports\\name.csv\"", "name.csv");
        names.put("attachment; filename=\"/tmp\\mixed/up\\name.csv\"", "name.csv");
        names.put("attachment; filename=\"up\\mixed/name.csv\"", "name.csv");
        for (String noName : List.of("attachment; filename=\"..\"", "attachment; filename=\" . \"",
                "attachment; filename=\"reports/\"", "attachment; filename=\"\"", "attachment", ";;;", "")) {
            names.put(noName, "audd-airplay.csv");
        }
        names.forEach((disposition, name) -> {
            answer(file("text/csv", CSV).setHeader("Content-Disposition", disposition));
            assertThat(api(false).reportFile(ReportOptions.builder(START, NEXT_DAY).build(), "csv").filename())
                .as(disposition).isEqualTo(name);
        });
    }

    @BothClients
    void reportFile_onlyAFileIsAFile(boolean async) {
        byte[] page = "<html>Sign in to this network</html>".getBytes(StandardCharsets.UTF_8);
        Map<String, MockResponse> unreadable = new LinkedHashMap<>();
        unreadable.put("JSON without an error", success(ROWS));
        unreadable.put("JSON that ends too early", file("application/json", "{\"status\": \"succ".getBytes(StandardCharsets.UTF_8)));
        unreadable.put("a web page", file("Text/HTML; charset=utf-8", page));
        unreadable.put("no content type", new MockResponse().setBody(new Buffer().write(CSV)));
        ReportOptions options = ReportOptions.builder(START, NEXT_DAY).build();
        unreadable.forEach((name, response) -> {
            String body = response.getBody().clone().readUtf8();
            answer(response);
            assertThatThrownBy(() -> api(async).reportFile(options, "csv")).as(name)
                .isInstanceOfSatisfying(AudDSerializationError.class, e -> assertThat(e.rawText()).isEqualTo(body));
        });

        answer(failure(612, "at most 93 days"), failure(906, "`timezone` must be an IANA name").setResponseCode(400));
        for (int code : new int[] {612, 906}) {
            assertThatThrownBy(() -> api(async).reportFile(options, "csv"))
                .isInstanceOfSatisfying(AudDInvalidRequestError.class, e -> assertThat(e.errorCode()).isEqualTo(code));
        }
        answer(file("text/csv", CSV).setResponseCode(404).setHeader("X-Request-Id", "request 404"),
            file("text/html", page).setResponseCode(502).setHeader("X-Request-Id", "request 502"));
        for (int status : new int[] {404, 502}) {
            assertThatThrownBy(() -> api(async).reportFile(options, "csv"))
                .isInstanceOfSatisfying(AudDServerError.class, e -> {
                    assertThat(e.httpStatus()).isEqualTo(status);
                    assertThat(e.requestId()).isEqualTo("request " + status);
                });
        }
        answer(file("application/octet-stream", CSV));
        assertThat(api(async).reportFile(options, "csv").content()).isEqualTo(CSV);
    }

    // --- Repeating, time limits, events ---

    @BothClients
    void everyMethod_isRepeatedLikeOtherReads_withTheWholeTimeForEachAttempt(boolean async) {
        List<Integer> readTimeouts = new CopyOnWriteArrayList<>();
        OkHttpClient own = new OkHttpClient.Builder().addInterceptor(chain -> {
            readTimeouts.add(chain.readTimeoutMillis());
            return chain.proceed(chain.request());
        }).build();
        Api api = open(client().maxRetries(3).httpClient(own), async);
        api.calls().forEach((name, call) -> {
            asked.clear();
            readTimeouts.clear();
            answer(new MockResponse().setResponseCode(429), new MockResponse().setResponseCode(502), goodAnswerFor(name));
            call.run();
            assertThat(asked).as(name).hasSize(3).containsOnly(asked.get(0));
            int limit = name.startsWith("plays") ? 90_000 : 150_000;
            assertThat(readTimeouts).as(name).containsExactly(limit, limit, limit);
        });
        assertThat(tokens).containsOnly("test");
    }

    @BothClients
    void everyMethod_waitsLongerThanTheServer(boolean async) {
        // The standard timeout, and how long plays and reports wait with it, in seconds.
        for (int[] limits : new int[][] {{1, 90, 150}, {120, 120, 150}, {300, 300, 300}, {0, 0, 0}}) {
            List<Integer> readTimeouts = new CopyOnWriteArrayList<>();
            OkHttpClient own = new OkHttpClient.Builder()
                .callTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .addInterceptor(chain -> {
                    readTimeouts.add(chain.readTimeoutMillis());
                    readTimeouts.add((int) TimeUnit.NANOSECONDS.toMillis(chain.call().timeout().timeoutNanos()));
                    return chain.proceed(chain.request());
                }).build();
            Api api = open(client().standardTimeoutSeconds(limits[0]).httpClient(own), async);
            api.calls().forEach((name, call) -> {
                readTimeouts.clear();
                answer(goodAnswerFor(name));
                call.run();
                int limit = 1000 * (name.startsWith("plays") ? limits[1] : limits[2]);
                assertThat(readTimeouts).as("%s with a standard timeout of %d s", name, limits[0]).containsExactly(limit, 0);
            });
        }
    }

    @BothClients
    void everyMethod_isNotCutOffByTheLimitOfAnInjectedClient(boolean async) {
        OkHttpClient own = new OkHttpClient.Builder().callTimeout(150, TimeUnit.MILLISECONDS).build();
        Api api = open(client().httpClient(own), async);
        api.calls().forEach((name, call) -> {
            answer(goodAnswerFor(name).setHeadersDelay(300, TimeUnit.MILLISECONDS));
            call.run();
        });
        assertThat(asked).hasSize(4);
    }

    @BothClients
    void everyMethod_reportsAFailedConnection(boolean async) throws IOException {
        String nobody;
        try (ServerSocket socket = new ServerSocket(0)) {
            nobody = "http://127.0.0.1:" + socket.getLocalPort();
        }
        open(client().apiBase(nobody), async).calls().forEach((name, call) ->
            assertThatThrownBy(call::run).as(name).isInstanceOf(AudDConnectionError.class)
                .hasCauseInstanceOf(IOException.class));
    }

    @BothClients
    void everyMethod_emitsNoEvents_likeOtherStreamCalls(boolean async) {
        List<AudDEvent> events = new CopyOnWriteArrayList<>();
        Api api = open(client().onEvent(events::add), async);
        api.calls().forEach((name, call) -> {
            answer(goodAnswerFor(name));
            call.run();
        });
        assertThat(asked).hasSize(4);
        assertThat(events).isEmpty();
    }

    // --- Helpers ---

    /** The new methods of one of the two clients. With the async one, a call waits for its result. */
    private static final class Api implements AutoCloseable {
        private final AudD blocking;
        private final AsyncAudD async;

        Api(AudD blocking, AsyncAudD async) {
            this.blocking = blocking;
            this.async = async;
        }

        /** Only calls the method: nothing is read or waited for. */
        void startPlays(PlaysOptions options, Consumer<StreamPlay> consumer) {
            if (async != null) async.streams().plays(options, consumer);
            else blocking.streams().plays(options);
        }

        void plays(PlaysOptions options, Consumer<StreamPlay> consumer) {
            if (async != null) await(async.streams().plays(options, consumer));
            else blocking.streams().plays(options).forEach(consumer);
        }

        List<StreamPlay> plays(PlaysOptions options) {
            List<StreamPlay> all = new CopyOnWriteArrayList<>();
            plays(options, all::add);
            return all;
        }

        StreamPlaysPage playsPage(PlaysPageOptions options) {
            return async != null ? await(async.streams().playsPage(options)) : blocking.streams().playsPage(options);
        }

        List<StreamReportRow> report(ReportOptions options) {
            return async != null ? await(async.streams().report(options)) : blocking.streams().report(options);
        }

        StreamReportFile reportFile(ReportOptions options, String format) {
            return async != null
                ? await(async.streams().reportFile(options, format))
                : blocking.streams().reportFile(options, format);
        }

        Map<String, Runnable> calls() {
            ReportOptions day = ReportOptions.builder(START, NEXT_DAY).build();
            Map<String, Runnable> calls = new LinkedHashMap<>();
            calls.put("plays", () -> plays(PlaysOptions.defaults()));
            calls.put("playsPage", () -> playsPage(PlaysPageOptions.defaults()));
            calls.put("report", () -> report(day));
            calls.put("reportFile", () -> reportFile(day, "csv"));
            return calls;
        }

        @Override public void close() {
            if (async != null) async.close();
            else blocking.close();
        }
    }

    private static MockResponse goodAnswerFor(String method) {
        switch (method) {
            case "report": return success(ROWS);
            case "reportFile": return file("text/csv", CSV);
            default: return page("null", FIRST);
        }
    }

    private AudD.Builder client() {
        return AudD.builder().apiToken("test").apiBase(server.url("/").toString().replaceAll("/$", ""))
            .maxRetries(1).backoffFactorMs(1);
    }

    private Api open(AudD.Builder client, boolean async) {
        Api api = async ? new Api(null, client.buildAsync()) : new Api(client.build(), null);
        toClose.add(api);
        return api;
    }

    private Api api(boolean async) { return open(client(), async); }
    private AudD blocking() { return api(false).blocking; }
    private AsyncAudD async() { return api(true).async; }

    /** The result of a future, or what it failed with. */
    private static <T> T await(CompletableFuture<T> future) {
        try {
            return future.get(10, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            throw (RuntimeException) e.getCause();
        } catch (InterruptedException | TimeoutException e) {
            throw new AssertionError(e);
        }
    }

    /** One request came, and no other one follows. */
    private void assertOnlyOneRequest() throws InterruptedException {
        assertThat(server.takeRequest(10, TimeUnit.SECONDS)).isNotNull();
        assertThat(server.takeRequest(300, TimeUnit.MILLISECONDS)).isNull();
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private static List<String> ids(Iterable<StreamPlay> plays) {
        List<String> ids = new ArrayList<>();
        for (StreamPlay play : plays) ids.add(play.playId());
        return ids;
    }

    private void answer(MockResponse... responses) { answers.addAll(Arrays.asList(responses)); }

    private static MockResponse file(String contentType, byte[] body) {
        return new MockResponse().setHeader("Content-Type", contentType).setBody(new Buffer().write(body));
    }

    private static MockResponse success(String result) {
        return file("application/json; charset=utf-8",
            json("{'status': 'success', 'result': " + result + "}").getBytes(StandardCharsets.UTF_8));
    }

    private static MockResponse failure(int code, String message) {
        return file("application/json; charset=utf-8", json("{'status': 'error', 'error': {'error_code': " + code
            + ", 'error_message': '" + message.replace('\'', '\u2019') + "'}}").getBytes(StandardCharsets.UTF_8));
    }

    /** A page with these plays. The cursor is a JSON value. */
    private static MockResponse page(String cursor, String... plays) {
        return success("{'plays': [" + String.join(",", plays) + "], 'next_cursor': " + cursor + "}");
    }

    /** JSON that is written with ' instead of ". */
    private static String json(String text) { return text.replace('\'', '"'); }

    private static JsonNode tree(String json) {
        try {
            return new ObjectMapper().readTree(json);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static Map<String, String> formFields(RecordedRequest request) {
        Map<String, String> fields = new HashMap<>();
        String boundary = MediaType.get(request.getHeader("Content-Type")).parameter("boundary");
        try (MultipartReader reader = new MultipartReader(request.getBody(), boundary)) {
            for (MultipartReader.Part part = reader.nextPart(); part != null; part = reader.nextPart()) {
                String name = part.headers().get("Content-Disposition").replaceAll(".*name=\"(.*)\".*", "$1");
                fields.merge(name, part.body().readUtf8(), (one, two) -> one + " and " + two);
            }
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        return fields;
    }
}
