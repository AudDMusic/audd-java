package io.audd.customcatalog;

import com.fasterxml.jackson.databind.JsonNode;
import io.audd.errors.AudDConnectionError;
import io.audd.internal.HttpClient;
import io.audd.internal.HttpResponse;
import io.audd.internal.ResponseDecoder;
import io.audd.internal.RetryPolicy;
import io.audd.internal.SourcePreparer;
import io.audd.models.CatalogSong;
import okhttp3.RequestBody;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Sync client for the custom-catalog endpoints. <strong>Not</strong> for
 * recognition — see method docs.
 */
public final class CustomCatalog {
    private final HttpClient http;
    private final RetryPolicy uploadPolicy;
    private final RetryPolicy readPolicy;
    private final RetryPolicy mutatingPolicy;
    private final Consumer<String> onDeprecation;
    private final String apiBase;

    public CustomCatalog(HttpClient http, RetryPolicy uploadPolicy, RetryPolicy readPolicy, RetryPolicy mutatingPolicy,
                         Consumer<String> onDeprecation, String apiBase) {
        this.http = http;
        this.uploadPolicy = uploadPolicy;
        this.readPolicy = readPolicy;
        this.mutatingPolicy = mutatingPolicy;
        this.onDeprecation = onDeprecation;
        this.apiBase = apiBase;
    }

    /**
     * <strong>This is NOT how you submit audio for music recognition.</strong>
     * For recognition, use {@code AudD.recognize(...)} (or
     * {@code AudD.recognizeEnterprise(...)} to scan beyond the first 12 seconds
     * of a file).
     * This method adds a song to your <strong>private fingerprint catalog</strong>
     * so AudD's recognition can later identify <em>your own</em> tracks for
     * <em>your account only</em>. Requires special access — contact
     * api@audd.io if you need it enabled. With this access, {@code recognize}
     * searches your catalog instead of our music database.
     *
     * <p>Calling again with the same {@code audioId} replaces the song. Track
     * {@code audioId} &harr; song mappings on your side: {@link #list()}
     * returns the IDs that are in the catalog, and {@link #delete(long)}
     * removes a song.</p>
     *
     * <p>The upload is sent once and never retried automatically, whatever
     * {@code maxRetries} is set to: check the error before sending it again
     * (an upload to an {@code audioId} that already holds a song replaces
     * it).</p>
     *
     * <p>The formats and the limits:
     * <a href="https://docs.audd.io/upload_audio_endpoint">docs.audd.io/upload_audio_endpoint</a></p>
     *
     * @param audioId integer slot in your custom catalog
     * @param source URL string, file path, Path, File, byte[], or InputStream
     */
    public void add(int audioId, Object source) {
        add((long) audioId, source);
    }

    /** {@link #add(int, Object)} for a {@code long} audio_id. */
    public void add(long audioId, Object source) {
        SourcePreparer.Prepared prepared;
        try {
            prepared = SourcePreparer.prepare(source);
        } catch (IOException e) {
            throw new AudDConnectionError("could not prepare source: " + e.getMessage(), e);
        }
        Map<String, String> base = new HashMap<>();
        base.put("audio_id", String.valueOf(audioId));

        send(uploadPolicy, () -> {
            Map<String, String> data = new HashMap<>(base);
            RequestBody body = null;
            if (prepared.isUrl()) {
                data.put("url", prepared.urlField());
            } else {
                body = prepared.reopener().open();
            }
            return http.postAndWait(apiBase + "/upload/", data, body, CatalogSongs.WAIT_MS);
        });
    }

    /**
     * All the songs in your catalog, sorted by their {@code audioId}. A song
     * that's still being added isn't in the list yet.
     */
    public List<CatalogSong> list() {
        return CatalogSongs.parse(send(readPolicy,
            () -> http.postAndWait(apiBase + "/list/", Map.of(), CatalogSongs.WAIT_MS)));
    }

    /**
     * Remove a song from your catalog. It isn't recognized anymore after that.
     * If there's no song with this {@code audioId}, that isn't an error.
     */
    public void delete(long audioId) {
        Map<String, String> data = Map.of("audio_id", String.valueOf(audioId));
        send(mutatingPolicy, () -> http.postAndWait(apiBase + "/delete/", data, CatalogSongs.WAIT_MS));
    }

    private JsonNode send(RetryPolicy policy, RetryPolicy.SyncCall call) {
        HttpResponse resp;
        try {
            resp = policy.runSync(call);
        } catch (IOException e) {
            throw new AudDConnectionError(e.getMessage() == null ? "connection error" : e.getMessage(), e);
        }
        // customCatalogContext=true upgrades 904/905 to AudDCustomCatalogAccessError.
        return ResponseDecoder.decodeOrRaise(resp, onDeprecation, true);
    }
}
