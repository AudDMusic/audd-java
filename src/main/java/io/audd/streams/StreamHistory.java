package io.audd.streams;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.audd.errors.AudDSerializationError;
import io.audd.internal.HttpResponse;
import io.audd.internal.Json;
import io.audd.internal.ResponseDecoder;
import io.audd.models.ForwardCompatible;
import io.audd.models.StreamPlay;
import io.audd.models.StreamPlaysPage;
import io.audd.models.StreamReportFile;
import io.audd.models.StreamReportRow;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Stored plays and airplay reports: the form fields of a request, and what the answers mean. No HTTP. */
final class StreamHistory {
    // The API gives up after 1 minute for plays and after 2 minutes for a report.
    static final long PLAYS_WAIT_MS = 90_000;
    static final long REPORT_WAIT_MS = 150_000;

    private static final long DAY_S = 86_400;
    /** One request can ask for at most 92 days. */
    private static final long PART_S = 90 * DAY_S;
    private static final long HUNDRED_YEARS_S = 36_525 * DAY_S;

    private static final ObjectMapper MAPPER = Json.mapper();
    private static final Pattern FILENAME = Pattern.compile("filename=\"?([^\";]+)");

    private StreamHistory() {}

    static List<Long> radioIds(long[] radioIds) {
        return radioIds(Arrays.stream(radioIds).boxed().collect(Collectors.toList()));
    }

    /** A copy, so that a later change of the caller's collection has no effect. */
    static List<Long> radioIds(Collection<? extends Number> radioIds) {
        if (radioIds.isEmpty()) {
            throw new IllegalArgumentException("radioIds is empty. Leave it out to ask for all of your streams");
        }
        return radioIds.stream().map(Number::longValue).collect(Collectors.toUnmodifiableList());
    }

    static Map<String, String> playsPageFields(PlaysPageOptions opts) {
        PlaysPageOptions o = opts == null ? PlaysPageOptions.defaults() : opts;
        Map<String, String> fields = fields(o.extraParameters(), o.radioIds(), seconds(o.from()), seconds(o.to()));
        put(fields, "order", o.order());
        put(fields, "limit", o.limit());
        put(fields, "cursor", o.cursor());
        return fields;
    }

    static Map<String, String> reportFields(ReportOptions o) {
        Map<String, String> fields = fields(o.extraParameters(), o.radioIds(), seconds(o.from()), seconds(o.to()));
        put(fields, "group_by", o.groupBy());
        put(fields, "timezone", o.timezone());
        return fields;
    }

    static Map<String, String> reportFileFields(ReportOptions o, String format) {
        if (format == null) throw new IllegalArgumentException("format is required: \"csv\" or \"xlsx\"");
        Map<String, String> fields = reportFields(o);
        fields.put("format", format);
        return fields;
    }

    private static Map<String, String> fields(Map<String, String> extra, List<Long> radioIds, Long from, Long to) {
        Map<String, String> fields = new HashMap<>();
        if (extra != null) fields.putAll(extra);
        if (radioIds != null) {
            put(fields, "radio_id", radioIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        }
        put(fields, "from_time", from);
        put(fields, "to_time", to);
        return fields;
    }

    /** Only what has a value is sent. */
    private static void put(Map<String, String> fields, String name, Object value) {
        if (value != null) fields.put(name, value.toString());
    }

    /** Whole seconds since 1970, rounded down. */
    private static Long seconds(Instant time) {
        return time == null ? null : time.getEpochSecond();
    }

    /**
     * The first request of each part of the time range, in the order of the
     * plays. For the pages after it, see {@link #addNextPage}.
     */
    static Deque<Map<String, String>> playsRequests(PlaysOptions opts, Instant now) {
        PlaysOptions o = opts == null ? PlaysOptions.defaults() : opts;
        Long from = seconds(o.from());
        Long to = seconds(o.to());
        long end = to == null ? now.getEpochSecond() : to;
        if (from != null && end - from > HUNDRED_YEARS_S) {
            // It would be split into thousands of requests.
            throw new IllegalArgumentException("from and to are more than 100 years apart. For all plays until now, "
                + "leave out to. For milliseconds, use Instant.ofEpochMilli");
        }
        Deque<Map<String, String>> requests = new ArrayDeque<>();
        // A rest of up to a day goes into the last part. "The last 5 seconds" would fail as a request
        // of its own if the clock here is a bit fast: it would begin in the server's future.
        for (; from != null && end - from > PART_S + DAY_S; from += PART_S) {
            add(requests, o, from, from + PART_S);
        }
        add(requests, o, from, to);
        return requests;
    }

    private static void add(Deque<Map<String, String>> requests, PlaysOptions o, Long from, Long to) {
        Map<String, String> fields = fields(o.extraParameters(), o.radioIds(), from, to);
        put(fields, "order", o.order());
        put(fields, "limit", o.pageSize());
        if ("desc".equals(o.order())) requests.addFirst(fields);
        else requests.addLast(fields);
    }

    /** Puts the request for the page after {@code page} in front, if there is one. */
    static void addNextPage(Deque<Map<String, String>> requests, StreamPlaysPage page, Map<String, String> request) {
        if (page.nextCursor() == null) return;
        Map<String, String> next = new HashMap<>(request);
        next.keySet().removeAll(Set.of("radio_id", "from_time", "to_time", "order")); // the cursor has them
        next.put("cursor", page.nextCursor());
        requests.addFirst(next);
    }

    static StreamPlaysPage parsePlaysPage(JsonNode body) {
        JsonNode result = body.path("result");
        List<StreamPlay> plays = new ArrayList<>();
        for (JsonNode play : objects(result.path("plays"))) plays.add(CallbackHelpers.parsePlay(play));
        StreamPlaysPage page = parse(result, StreamPlaysPage.class);
        page.setPlays(plays);
        if ("".equals(page.nextCursor)) page.nextCursor = null;
        return page;
    }

    static List<StreamReportRow> parseReport(JsonNode body) {
        List<StreamReportRow> rows = new ArrayList<>();
        for (JsonNode row : objects(body.path("result").path("rows"))) rows.add(parse(row, StreamReportRow.class));
        return rows;
    }

    /** The entries of a list. Lenient: what isn't an object is skipped, and without a list, there are none. */
    private static List<JsonNode> objects(JsonNode list) {
        List<JsonNode> objects = new ArrayList<>();
        if (list.isArray()) {
            for (JsonNode entry : list) {
                if (entry.isObject()) objects.add(entry);
            }
        }
        return objects;
    }

    private static <T extends ForwardCompatible> T parse(JsonNode node, Class<T> type) {
        try {
            T parsed = MAPPER.treeToValue(node.isObject() ? node : MAPPER.createObjectNode(), type);
            parsed.setRawResponse(node);
            return parsed;
        } catch (JsonProcessingException e) {
            throw new AudDSerializationError("Failed to decode " + type.getSimpleName(), node.toString());
        }
    }

    static StreamReportFile parseReportFile(HttpResponse resp, String format, Consumer<String> onDeprecation) {
        if (resp.content() == null || resp.httpStatus() >= ResponseDecoder.HTTP_CLIENT_ERROR_FLOOR) {
            ResponseDecoder.decodeOrRaise(resp, onDeprecation, false);
            throw new AudDSerializationError("Expected a " + format + " file, got JSON", resp.rawText());
        }
        Matcher found = FILENAME.matcher(resp.contentDisposition());
        String name = found.find() ? found.group(1) : "";
        // Only the name: a folder in it would be a surprise for somebody who saves the file.
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1)
            .replaceAll("^[. ]+|[. ]+$", "");
        return new StreamReportFile(name.isEmpty() ? "audd-airplay." + format : name, resp.content());
    }
}
