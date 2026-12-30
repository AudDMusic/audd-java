package io.audd.models;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * One candidate song in a stream-callback recognition match.
 * {@link StreamCallbackMatch#song()} is the top match; any others are other
 * candidates for the same play, and may have a different {@code artist} or
 * {@code title}.
 */
public final class StreamCallbackSong extends ForwardCompatible {
    /** Set when the song is from your own catalog: the ID you passed to {@code customCatalog().add}. */
    @JsonProperty("audio_id") public Integer audioId;
    private Long audioIdLong;
    @JsonProperty("artist") public String artist;
    @JsonProperty("title") public String title;
    @JsonProperty("score") public Integer score;
    @JsonProperty("album") public String album;
    @JsonProperty("release_date") public String releaseDate;
    @JsonProperty("label") public String label;
    @JsonProperty("song_link") public String songLink;
    @JsonProperty("isrc") public String isrc;
    @JsonProperty("upc") public String upc;
    @JsonProperty("apple_music") public AppleMusicMetadata appleMusic;
    @JsonProperty("spotify") public SpotifyMetadata spotify;
    @JsonProperty("deezer") public DeezerMetadata deezer;
    /** @deprecated Napster has shut down, and the API no longer returns its data. */
    @Deprecated @JsonProperty("napster") public NapsterMetadata napster;
    @JsonProperty("musicbrainz") public List<MusicBrainzEntry> musicbrainz;

    public Integer audioId() { return audioId; }

    /** Internal: takes the ID from the JSON. {@link #audioId} stays null if it doesn't fit into an int. */
    @JsonProperty("audio_id")
    public void setAudioId(Long id) {
        audioIdLong = id;
        audioId = id == null || id != id.intValue() ? null : id.intValue();
    }

    /**
     * {@link #audioId()} for an {@code audio_id} of any size. An ID above
     * {@link Integer#MAX_VALUE}, such as a barcode, is only here, and
     * {@link #audioId()} returns null for it.
     */
    @JsonProperty("audio_id")
    public Long audioIdLong() { return audioId != null ? Long.valueOf(audioId) : audioIdLong; }

    public String artist() { return artist; }
    public String title() { return title; }
    public Integer score() { return score; }
    public String album() { return album; }
    public String releaseDate() { return releaseDate; }
    public String label() { return label; }
    public String songLink() { return songLink; }
    public String isrc() { return isrc; }
    public String upc() { return upc; }
    public AppleMusicMetadata appleMusic() { return appleMusic; }
    public SpotifyMetadata spotify() { return spotify; }
    public DeezerMetadata deezer() { return deezer; }
    /** @deprecated Napster has shut down, and the API no longer returns its data. */
    @Deprecated public NapsterMetadata napster() { return napster; }
    public List<MusicBrainzEntry> musicbrainz() { return musicbrainz; }
}
