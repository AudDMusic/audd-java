package io.audd.internal;

/**
 * Cost-aware retry classification.
 *
 * <ul>
 *   <li>READ — idempotent reads (streams.list, streams.getCallbackUrl,
 *       streams.plays, playsPage, report, reportFile):
 *       retry on 408/429/5xx + any connection error.</li>
 *   <li>RECOGNITION — recognize / recognizeEnterprise / advanced.findLyrics:
 *       retry on pre-upload connection failures + 5xx. DO NOT retry on
 *       read-timeout-after-upload (cost protection).</li>
 *   <li>MUTATING — streams.add / set_url / delete / setCallbackUrl:
 *       retry only on pre-upload connection failures.
 *       DO NOT retry on 5xx (the side effect may have happened).</li>
 * </ul>
 *
 * <p>custom_catalog.add is sent once and never retried: it runs under a
 * MUTATING policy capped at a single attempt.</p>
 */
public enum RetryClass {
    READ, RECOGNITION, MUTATING
}
