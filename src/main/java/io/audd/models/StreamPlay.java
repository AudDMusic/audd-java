package io.audd.models;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One stored play of a song on a stream: what the callback for it had, plus
 * an ID and a start time. Code for a {@link StreamCallbackMatch} also works
 * with a play.
 *
 * <p>{@link #song()} is never null here: for a play without a song, it's a
 * song without any values. {@link #playLength()} is {@code null} for streams
 * that you added with {@code callbacks="before"}.</p>
 */
@JsonIgnoreProperties("results") // song() and alternatives() have them
public final class StreamPlay extends StreamCallbackMatch {
    @JsonProperty("play_id") public String playId;
    @JsonProperty("start_time") public Long startTime;

    /** The ID of the play. It's the same in every request, so you can use it as a key. */
    public String playId() { return playId; }

    /** When the play started, in seconds since 1970. {@link #timestamp()} has the same time as text, in UTC. */
    public Long startTime() { return startTime; }
}
