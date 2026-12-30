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
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Async client for the custom-catalog endpoints. <strong>Not</strong> for recognition. */
public final class AsyncCustomCatalog {
    private final HttpClient http;
    private final RetryPolicy uploadPolicy;
    private final RetryPolicy readPolicy;
    private final RetryPolicy mutatingPolicy;
    private final Consumer<String> onDeprecation;
    private final String apiBase;

    public AsyncCustomCatalog(HttpClient http, RetryPolicy uploadPolicy, RetryPolicy readPolicy,
                              RetryPolicy mutatingPolicy, Consumer<String> onDeprecation, String apiBase) {
        this.http = http;
        this.uploadPolicy = uploadPolicy;
        this.readPolicy = readPolicy;
        this.mutatingPolicy = mutatingPolicy;
        this.onDeprecation = onDeprecation;
        this.apiBase = apiBase;
    }

    /**
     * See {@link CustomCatalog#add(int, Object)}. NOT for music recognition.
     * Sent once and never retried automatically.
     */
    public CompletableFuture<Void> add(int audioId, Object source) {
        return add((long) audioId, source);
    }

    /** {@link #add(int, Object)} for a {@code long} audio_id. */
    public CompletableFuture<Void> add(long audioId, Object source) {
        SourcePreparer.Prepared prepared;
        try {
            prepared = SourcePreparer.prepare(source);
        } catch (IOException e) {
            CompletableFuture<Void> f = new CompletableFuture<>();
            f.completeExceptionally(new AudDConnectionError("could not prepare source: " + e.getMessage(), e));
            return f;
        }
        Map<String, String> base = new HashMap<>();
        base.put("audio_id", String.valueOf(audioId));

        return send(uploadPolicy, () -> {
            Map<String, String> data = new HashMap<>(base);
            RequestBody body;
            try {
                if (prepared.isUrl()) {
                    data.put("url", prepared.urlField());
                    body = null;
                } else {
                    body = prepared.reopener().open();
                }
            } catch (IOException e) {
                CompletableFuture<HttpResponse> f = new CompletableFuture<>();
                f.completeExceptionally(e);
                return f;
            }
            return http.postAndWaitAsync(apiBase + "/upload/", data, body, CatalogSongs.WAIT_MS);
        }).thenApply(body -> null);
    }

    /** See {@link CustomCatalog#list()}. */
    public CompletableFuture<List<CatalogSong>> list() {
        return send(readPolicy, () -> http.postAndWaitAsync(apiBase + "/list/", Map.of(), CatalogSongs.WAIT_MS))
            .thenApply(CatalogSongs::parse);
    }

    /** See {@link CustomCatalog#delete(long)}. */
    public CompletableFuture<Void> delete(long audioId) {
        Map<String, String> data = Map.of("audio_id", String.valueOf(audioId));
        return send(mutatingPolicy, () -> http.postAndWaitAsync(apiBase + "/delete/", data, CatalogSongs.WAIT_MS))
            .thenApply(body -> null);
    }

    private CompletableFuture<JsonNode> send(RetryPolicy policy, Supplier<CompletableFuture<HttpResponse>> call) {
        return policy.runAsync(call).thenApply(resp -> ResponseDecoder.decodeOrRaise(resp, onDeprecation, true));
    }
}
