package io.audd.models;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * Internal helper: resolve {@code lis.tn} redirect URLs from a
 * {@code song_link}. Package-private; consumers should use
 * {@link RecognitionResult#streamingUrl(StreamingProvider)} or
 * {@link EnterpriseMatch#streamingUrl(StreamingProvider)} instead.
 */
final class StreamingUrls {
    private StreamingUrls() {}

    /**
     * Return {@code "<songLink>?<key>"} only when {@code songLink} is on
     * {@code lis.tn}. Returns {@code null} for non-lis.tn (e.g., YouTube
     * song_links), when {@code songLink} is null/empty, and when the provider
     * has no redirect.
     */
    static String lisTnRedirect(String songLink, StreamingProvider provider) {
        String key = provider.lisTnKey();
        if (key == null || songLink == null || songLink.isEmpty()) return null;
        URI uri;
        try {
            uri = new URI(songLink);
        } catch (URISyntaxException e) {
            return null;
        }
        if (!"lis.tn".equals(uri.getHost())) return null;
        String sep = uri.getRawQuery() != null && !uri.getRawQuery().isEmpty() ? "&" : "?";
        return songLink + sep + key;
    }
}
