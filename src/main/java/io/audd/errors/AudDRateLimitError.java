package io.audd.errors;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;

/**
 * 611 / 613 / 614 — per-stream daily rate limit, too many test callbacks in a
 * minute, or too many uploads to your custom catalog at once (and HTTP 429).
 */
public final class AudDRateLimitError extends AudDApiError {
    public AudDRateLimitError(int errorCode, String message, int httpStatus, String requestId,
                              Map<String, Object> requestedParams, String requestMethod,
                              String brandedMessage, JsonNode rawResponse) {
        super(errorCode, message, httpStatus, requestId, requestedParams, requestMethod, brandedMessage, rawResponse);
    }
}
