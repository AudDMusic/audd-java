package io.audd.models;

/**
 * Streaming services reachable via the lis.tn redirect helper and (where
 * applicable) via direct URLs in the matching metadata block.
 *
 * <p>Use with {@link RecognitionResult#streamingUrl(StreamingProvider)} and
 * {@link EnterpriseMatch#streamingUrl(StreamingProvider)}.
 */
public enum StreamingProvider {
    SPOTIFY("spotify", "spotify"),
    APPLE_MUSIC("apple_music", "apple"),
    DEEZER("deezer", "deezer"),
    /**
     * @deprecated Napster has shut down: {@code streamingUrl(NAPSTER)} returns
     *     {@code null}, and {@code streamingUrls()} leaves Napster out.
     */
    @Deprecated
    NAPSTER("napster", null),
    YOUTUBE("youtube", "youtube");

    private final String slug;
    private final String lisTnKey;

    StreamingProvider(String slug, String lisTnKey) {
        this.slug = slug;
        this.lisTnKey = lisTnKey;
    }

    /** Stable name of the provider, such as {@code "apple_music"}. */
    public String slug() {
        return slug;
    }

    /** What to add to a lis.tn link to be redirected here; {@code null} when there is no redirect. */
    String lisTnKey() {
        return lisTnKey;
    }
}
