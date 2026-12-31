package com.netscope.api;

import com.netscope.api.dto.ApiErrorResponse;
import com.netscope.discovery.NetScopeManagementBusyException;
import com.netscope.discovery.NetScopeManagementException;
import com.netscope.discovery.NetScopeRuntimeUnavailableException;
import com.netscope.discovery.NetScopeManagementShutdownException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Instant;
import java.util.logging.Level;
import java.util.logging.Logger;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger LOGGER = Logger.getLogger(ApiExceptionHandler.class.getName());

    @ExceptionHandler(ApiResourceNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> missingResource(ApiResourceNotFoundException exception) {
        return response(HttpStatus.NOT_FOUND, "NOT_FOUND", "The requested resource was not found.");
    }

    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    public ResponseEntity<ApiErrorResponse> notFound(Exception exception) {
        return response(HttpStatus.NOT_FOUND, "NOT_FOUND", "The requested resource was not found.");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> methodNotAllowed(
            HttpRequestMethodNotSupportedException exception) {
        return response(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED",
                "The HTTP method is not supported for this resource.");
    }

    @ExceptionHandler(NetScopeManagementBusyException.class)
    public ResponseEntity<ApiErrorResponse> managementBusy(NetScopeManagementBusyException exception) {
        return response(HttpStatus.CONFLICT, "MANAGEMENT_IN_PROGRESS",
                "Another system-management operation is already in progress.");
    }

    @ExceptionHandler({NetScopeManagementException.class, NetScopeRuntimeUnavailableException.class,
            NetScopeManagementShutdownException.class})
    public ResponseEntity<ApiErrorResponse> managementUnavailable(RuntimeException exception) {
        return response(HttpStatus.SERVICE_UNAVAILABLE, "RUNTIME_UNAVAILABLE",
                "The NetScope runtime is temporarily unavailable.");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> invalidRequest(IllegalArgumentException exception) {
        return response(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "The request is invalid.");
    }

    @ExceptionHandler(EventStreamAccessException.class)
    public ResponseEntity<ApiErrorResponse> eventStreamAccessDenied(
            EventStreamAccessException exception) {
        return response(HttpStatus.FORBIDDEN, "EVENT_STREAM_UNAVAILABLE",
                "Live event streaming is unavailable when remote API access is enabled.");
    }

    @ExceptionHandler(EventStreamUnavailableException.class)
    public ResponseEntity<ApiErrorResponse> eventStreamUnavailable(
            EventStreamUnavailableException exception) {
        return response(HttpStatus.SERVICE_UNAVAILABLE, "EVENT_STREAM_UNAVAILABLE",
                "Live event streaming is temporarily unavailable.");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> unexpected(Exception exception) {
        LOGGER.log(Level.SEVERE, "Unhandled API request failure", exception);
        return response(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "An unexpected error occurred.");
    }

    private ResponseEntity<ApiErrorResponse> response(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ApiErrorResponse(code, message, Instant.now()));
    }
}
