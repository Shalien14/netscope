package com.netscope.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
public class EventStreamController {
    private final SseEventStreamService streamService;
    private final boolean remoteAccessEnabled;

    public EventStreamController(
            SseEventStreamService streamService,
            @Value("${netscope.api.remote-access-enabled:false}") boolean remoteAccessEnabled) {
        this.streamService = streamService;
        this.remoteAccessEnabled = remoteAccessEnabled;
    }

    @GetMapping(path = "/api/v1/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(
            summary = "Stream live NetScope events",
            description = "Local-mode server-sent events. Named events are device.status.changed "
                    + "and sentinel.report.published, plus resync.required when a Last-Event-ID "
                    + "cursor can no longer be replayed. Event IDs are hub sequence numbers. "
                    + "This endpoint is unavailable when remote API access is enabled because "
                    + "native EventSource cannot send HTTP Basic credentials safely.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Server-sent event stream"),
            @ApiResponse(responseCode = "400", description = "The Last-Event-ID header is invalid"),
            @ApiResponse(responseCode = "403",
                    description = "Event streaming is unavailable when remote API access is enabled"),
            @ApiResponse(responseCode = "503",
                    description = "The in-process event stream is closed or not available")
    })
    public SseEmitter events(
            @RequestHeader(name = "Last-Event-ID", required = false) String lastEventIdHeader,
            HttpServletResponse response) {
        if (remoteAccessEnabled) {
            throw new EventStreamAccessException(
                    "Live event streaming is unavailable when remote API access is enabled.");
        }
        Long lastEventId = parseLastEventId(lastEventIdHeader);
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("X-Accel-Buffering", "no");
        return streamService.subscribe(lastEventId);
    }

    private Long parseLastEventId(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        long value;
        try {
            value = Long.parseLong(header.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    "Last-Event-ID must be a non-negative integer");
        }
        if (value < 0) {
            throw new IllegalArgumentException("Last-Event-ID must be a non-negative integer");
        }
        return value;
    }
}
