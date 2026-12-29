package com.netscope.api;

/** Raised when a client requests the event stream in a mode where it is not supported. */
public class EventStreamAccessException extends RuntimeException {
    public EventStreamAccessException(String message) {
        super(message);
    }
}
