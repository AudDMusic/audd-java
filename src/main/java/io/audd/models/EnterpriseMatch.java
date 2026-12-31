package io.audd.models;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A single match in an enterprise recognition response. Public-catalog and
 * custom-catalog matches share this single type — fields are nullable.
 *
 * <p>Use {@link #isCustomMatch()} / {@link #isPublicMatch()} to disambiguate.</p>
 */
public final class EnterpriseMatch extends ForwardCompatible {
    @JsonProperty("score") public Integer score;
    @JsonProperty("timecode") public String timecode;
    /** Custom-catalog match identifier (the audio_id you uploaded the track under). */
    @JsonProperty("audio_id") public Integer audioId;
    private Long audioIdLong;
    @JsonProperty("artist") public String artist;
    @JsonProperty("title") public String title;
    @JsonProperty("album") public String album;
    @JsonProperty("release_date") public String releaseDate;
    @JsonProperty("label") public String label;
    @JsonProperty("isrc") public String isrc;
    @JsonProperty("upc") public String upc;
    @JsonProperty("song_link") public String songLink;
    @JsonProperty("start_offset") public Integer startOffset;
    @JsonProperty("end_offset") public Integer endOffset;

    /**
     * Where this song starts in the user's file, in seconds. Computed from the
     * chunk offset plus {@link #startOffset}; null when the chunk offset can't
     * be parsed. Not a wire field.
     */
    @JsonIgnore public Double startSeconds;
    /**
     * Where this song ends in the user's file, in seconds. Computed from the
     * chunk offset plus {@link #endOffset}; null when there is no end offset, or
     * when the chunk offset can't be parsed. Not a wire field.
     */
    @JsonIgnore public Double endSeconds;

    public Integer score() { return score; }
    public String timecode() { return timecode; }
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
    public String album() { return album; }
    public String releaseDate() { return releaseDate; }
    public String label() { return label; }
    public String isrc() { return isrc; }
    public String upc() { return upc; }
    public String songLink() { return songLink; }
    public Integer startOffset() { return startOffset; }
    public Integer endOffset() { return endOffset; }
    public Double startSeconds() { return startSeconds; }
    public Double endSeconds() { return endSeconds; }

    @JsonIgnore
    public boolean isCustomMatch() { return audioIdLong() != null; }

    @JsonIgnore
    public boolean isPublicMatch() {
        return !isCustomMatch() && (artist != null || (title != null && !title.isEmpty()));
    }

    @JsonIgnore
    public String thumbnailUrl() {
        if (songLink == null || songLink.isEmpty()) return null;
        URI uri;
        try {
            uri = new URI(songLink);
        } catch (URISyntaxException e) {
            return null;
        }
        if (!"lis.tn".equals(uri.getHost())) return null;
        String sep = uri.getRawQuery() != null && !uri.getRawQuery().isEmpty() ? "&" : "?";
        return songLink + sep + "thumb";
    }

    /**
     * Redirect URL for a streaming provider — see
     * {@link RecognitionResult#streamingUrl(StreamingProvider)}.
     *
     * <p>Enterprise responses don't carry the per-provider metadata blocks, so
     * only the lis.tn redirect path applies. Returns {@code null} when
     * {@code songLink} is non-lis.tn (or null/empty).
     */
    @JsonIgnore
    public String streamingUrl(StreamingProvider provider) {
        if (provider == null) throw new IllegalArgumentException("provider is required");
        return StreamingUrls.lisTnRedirect(songLink, provider);
    }

    /**
     * All providers with a lis.tn redirect URL available. Empty map for
     * non-lis.tn (or absent) song_link.
     */
    @JsonIgnore
    public Map<StreamingProvider, String> streamingUrls() {
        Map<StreamingProvider, String> out = new LinkedHashMap<>();
        for (StreamingProvider p : StreamingProvider.values()) {
            String url = streamingUrl(p);
            if (url != null) out.put(p, url);
        }
        return out;
    }
}
