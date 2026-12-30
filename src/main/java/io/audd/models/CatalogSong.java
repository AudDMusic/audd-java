package io.audd.models;

import com.fasterxml.jackson.annotation.JsonProperty;

/** A song in your custom catalog. */
public final class CatalogSong extends ForwardCompatible {
    @JsonProperty("audio_id") public Long audioId;
    @JsonProperty("duration_ms") public Long durationMs;

    /** The ID that you passed to {@code customCatalog().add}. */
    public Long audioId() { return audioId; }

    /** How long the song is, in milliseconds. */
    public Long durationMs() { return durationMs; }
}
