package io.audd.customcatalog;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import io.audd.errors.AudDSerializationError;
import io.audd.internal.Json;
import io.audd.models.CatalogSong;

import java.util.ArrayList;
import java.util.List;

/** What {@link CustomCatalog} and {@link AsyncCustomCatalog} have in common. */
final class CatalogSongs {
    /** The API can take a minute to answer. */
    static final long WAIT_MS = 90_000;

    private CatalogSongs() {}

    /** Lenient: an entry that isn't an object is skipped, and without a list, there are no songs. */
    static List<CatalogSong> parse(JsonNode body) {
        List<CatalogSong> songs = new ArrayList<>();
        JsonNode result = body.path("result");
        if (!result.isArray()) return songs;
        for (JsonNode entry : result) {
            if (!entry.isObject()) continue;
            try {
                CatalogSong song = Json.mapper().treeToValue(entry, CatalogSong.class);
                song.setRawResponse(entry);
                songs.add(song);
            } catch (JsonProcessingException e) {
                throw new AudDSerializationError("Failed to decode CatalogSong", entry.toString());
            }
        }
        return songs;
    }
}
