package com.netscope.discovery;

/** Raised when a requested event cursor cannot be satisfied from the bounded replay buffer. */
public final class EventReplayUnavailableException extends RuntimeException {

    private final long requestedLastEventId;
    private final long oldestRetainedSequence;
    private final long latestSequence;

    public EventReplayUnavailableException(
            long requestedLastEventId, long oldestRetainedSequence, long latestSequence) {
        super("Events after sequence " + requestedLastEventId + " are unavailable; retained range is "
                + oldestRetainedSequence + ".." + latestSequence);
        this.requestedLastEventId = requestedLastEventId;
        this.oldestRetainedSequence = oldestRetainedSequence;
        this.latestSequence = latestSequence;
    }

    public long requestedLastEventId() {
        return requestedLastEventId;
    }

    public long oldestRetainedSequence() {
        return oldestRetainedSequence;
    }

    public long latestSequence() {
        return latestSequence;
    }
}
