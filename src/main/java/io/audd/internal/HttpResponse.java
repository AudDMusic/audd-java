package io.audd.internal;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Wraps a parsed HTTP response. {@code jsonBody} is the parsed JSON tree, or
 * {@code null} if the body did not parse as JSON. {@code rawText} preserves
 * the original response body for diagnostic purposes (e.g. when the body
 * isn't valid JSON). A response that is a file has neither: its bytes are in
 * {@code content}, which is {@code null} for all other responses.
 */
public final class HttpResponse {
    private final JsonNode jsonBody;
    private final int httpStatus;
    private final String requestId;
    private final String rawText;
    private final byte[] content;
    private final String contentDisposition;

    public HttpResponse(JsonNode jsonBody, int httpStatus, String requestId, String rawText) {
        this(jsonBody, httpStatus, requestId, rawText, null, "");
    }

    /** A response that is a file. */
    HttpResponse(int httpStatus, String requestId, byte[] content, String contentDisposition) {
        this(null, httpStatus, requestId, "", content, contentDisposition);
    }

    private HttpResponse(JsonNode jsonBody, int httpStatus, String requestId, String rawText,
                         byte[] content, String contentDisposition) {
        this.jsonBody = jsonBody;
        this.httpStatus = httpStatus;
        this.requestId = requestId;
        this.rawText = rawText == null ? "" : rawText;
        this.content = content;
        this.contentDisposition = contentDisposition;
    }

    public JsonNode jsonBody() { return jsonBody; }
    public int httpStatus() { return httpStatus; }
    public String requestId() { return requestId; }
    public String rawText() { return rawText; }
    public byte[] content() { return content; }
    public String contentDisposition() { return contentDisposition; }
}
