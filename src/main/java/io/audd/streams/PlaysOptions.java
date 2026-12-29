package io.audd.streams;

import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Options for {@link Streams#plays(PlaysOptions)} and its async equivalent.
 * All of them are optional: the defaults are the plays of all your streams in
 * the last 24 hours, the oldest first.
 */
public final class PlaysOptions {
    private final List<Long> radioIds;
    private final Instant from;
    private final Instant to;
    private final String order;
    private final int pageSize;
    private final Map<String, String> extraParameters;

    private PlaysOptions(Builder b) {
        this.radioIds = b.radioIds;
        this.from = b.from;
        this.to = b.to;
        this.order = b.order;
        this.pageSize = b.pageSize;
        this.extraParameters = b.extraParameters == null
            ? null
            : Collections.unmodifiableMap(new LinkedHashMap<>(b.extraParameters));
    }

    /** {@code null} for all streams. */
    public List<Long> radioIds() { return radioIds; }
    public Instant from() { return from; }
    public Instant to() { return to; }
    public String order() { return order; }
    public int pageSize() { return pageSize; }
    public Map<String, String> extraParameters() { return extraParameters; }

    public static PlaysOptions defaults() { return new Builder().build(); }
    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private List<Long> radioIds;
        private Instant from;
        private Instant to;
        private String order = "asc";
        private int pageSize = 100;
        private Map<String, String> extraParameters;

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
         * Plays that started at this time or later. Default: 24 hours before
         * {@link #to}. The time range can be of any length.
         */
        public Builder from(Instant from) { this.from = from; return this; }
        /** Plays that started before this time. Default: now. */
        public Builder to(Instant to) { this.to = to; return this; }
        /** {@code "asc"} for the oldest plays first (the default), {@code "desc"} for the newest. */
        public Builder order(String order) { this.order = order; return this; }
        /**
         * How many plays each request asks for, up to 1000 (default 100). A
         * larger number is faster, but if your callbacks have data from Apple
         * Music or Spotify, 1000 plays can be 12 MB.
         */
        public Builder pageSize(int pageSize) { this.pageSize = pageSize; return this; }
        /** Additional form fields the typed params don't cover. Typed params win on collision. */
        public Builder extraParameters(Map<String, String> extras) { this.extraParameters = extras; return this; }
        public PlaysOptions build() { return new PlaysOptions(this); }
    }
}
