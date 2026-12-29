package com.netscope.traffic;

/** Deterministic result classification for one counter sample against its checkpoint. */
public enum TrafficDeltaOutcome {
    /** First accepted sample; it establishes a baseline and produces no bytes. */
    BASELINE,
    /** A valid non-negative counter delta was measured. */
    MEASURED,
    /** Duplicate or older sample; ignored without changing the checkpoint. */
    DUPLICATE_OR_OUT_OF_ORDER,
    /** Sample is newer but arrived too late to cover a reliable contiguous interval. */
    GAP_DETECTED,
    /** Counter decreased without a known-width plausible wrap; no bytes are fabricated. */
    RESET,
    /** A required directional counter is missing in this or the previous sample. */
    MISSING_COUNTER,
    /** Time evidence is unusable (for example no monotonic clock and wall clock moved backward). */
    INVALID_INTERVAL
}
