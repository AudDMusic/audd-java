package io.audd.streams;

import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Options for {@link Streams#report(ReportOptions)},
 * {@link Streams#reportFile(ReportOptions, String)} and their async
 * equivalents. A report always needs a time range; the rest is optional.
 */
public final class ReportOptions {
    private final Instant from;
    private final Instant to;
    private final List<Long> radioIds;
    private final String groupBy;
    private final String timezone;
    private final Map<String, String> extraParameters;

    private ReportOptions(Builder b) {
        this.from = b.from;
        this.to = b.to;
        this.radioIds = b.radioIds;
        this.groupBy = b.groupBy;
        this.timezone = b.timezone;
        this.extraParameters = b.extraParameters == null
            ? null
            : Collections.unmodifiableMap(new LinkedHashMap<>(b.extraParameters));
    }

    public Instant from() { return from; }
    public Instant to() { return to; }
    /** {@code null} for all streams. */
    public List<Long> radioIds() { return radioIds; }
    public String groupBy() { return groupBy; }
    public String timezone() { return timezone; }
    public Map<String, String> extraParameters() { return extraParameters; }

    /**
     * A report about the plays that started at {@code from} or later, and
     * before {@code to}: up to 92 days.
     *
     * @throws IllegalArgumentException if one of the times is null
     */
    public static Builder builder(Instant from, Instant to) { return new Builder(from, to); }

    public static final class Builder {
        private final Instant from;
        private final Instant to;
        private List<Long> radioIds;
        private String groupBy;
        private String timezone;
        private Map<String, String> extraParameters;

        private Builder(Instant from, Instant to) {
            if (from == null || to == null) throw new IllegalArgumentException("a report needs both times, from and to");
            this.from = from;
            this.to = to;
        }

        /** The streams, up to 1000. Default: all of your streams, also the ones you've deleted. */
        public Builder radioIds(long... radioIds) {
            this.radioIds = StreamHistory.radioIds(radioIds);
            return this;
        }
        /** {@link #radioIds(long...)} for a collection, for example with the IDs from {@link Streams#list()}. */
        public Builder radioIds(Collection<? extends Number> radioIds) {
            this.radioIds = StreamHistory.radioIds(radioIds);
            return this;
        }
        /**
         * What gets a row of its own: {@code "stream,song,day"} (the default),
         * {@code "stream,song"}, {@code "song,day"} or {@code "song"}.
         */
        public Builder groupBy(String groupBy) { this.groupBy = groupBy; return this; }
        /** The time zone of the days, for example {@code "Europe/Berlin"} (default {@code "UTC"}). */
        public Builder timezone(String timezone) { this.timezone = timezone; return this; }
        /** Additional form fields the typed params don't cover. Typed params win on collision. */
        public Builder extraParameters(Map<String, String> extras) { this.extraParameters = extras; return this; }
        public ReportOptions build() { return new ReportOptions(this); }
    }
}
