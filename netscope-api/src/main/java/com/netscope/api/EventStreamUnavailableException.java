package com.netscope.api;

/** Raised when the in-process event stream cannot accept a new subscriber. */
public class EventStreamUnavailableException extends RuntimeException {
    public EventStreamUnavailableException(String message) {
        super(message);
    }

    public EventStreamUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
