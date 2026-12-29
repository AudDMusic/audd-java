package io.audd.models;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;

/**
 * How often one song was played. The report is by stream, song and day,
 * unless you asked for another grouping: {@link #radioId()} and
 * {@link #date()} are only there when it's by stream and by day.
 */
public final class StreamReportRow extends ForwardCompatible {
    @JsonProperty("radio_id") public Long radioId;
    @JsonProperty("date") public String date;
    @JsonProperty("artist") @JsonSetter(nulls = Nulls.SKIP) public String artist = "";
    @JsonProperty("title") @JsonSetter(nulls = Nulls.SKIP) public String title = "";
    @JsonProperty("album") @JsonSetter(nulls = Nulls.SKIP) public String album = "";
    @JsonProperty("label") @JsonSetter(nulls = Nulls.SKIP) public String label = "";
    @JsonProperty("isrc") @JsonSetter(nulls = Nulls.SKIP) public String isrc = "";
    @JsonProperty("upc") @JsonSetter(nulls = Nulls.SKIP) public String upc = "";
    @JsonProperty("audio_id") public Integer audioId;
    @JsonProperty("plays") @JsonSetter(nulls = Nulls.SKIP) public Integer plays = 0;
    @JsonProperty("play_length") @JsonSetter(nulls = Nulls.SKIP) public Long playLength = 0L;

    /** The stream, or {@code null} if the report isn't by stream. */
    public Long radioId() { return radioId; }

    /** The day as {@code YYYY-MM-DD}, in the time zone of the report, or {@code null} if it isn't by day. */
    public String date() { return date; }

    /** The artist. This and the other texts are {@code ""} if there is no value, and never null. */
    public String artist() { return artist; }
    public String title() { return title; }
    public String album() { return album; }
    public String label() { return label; }
    public String isrc() { return isrc; }
    public String upc() { return upc; }

    /** Set when the song is from your own catalog: the ID you passed to {@code customCatalog().add}. */
    public Integer audioId() { return audioId; }

    /** How many times the song was played. */
    public int plays() { return plays; }

    /**
     * How long the song was played in all of these plays together, in
     * seconds. Plays without a length count as 0, for example all plays of
     * streams that you added with {@code callbacks="before"}.
     */
    public long playLength() { return playLength; }
}
