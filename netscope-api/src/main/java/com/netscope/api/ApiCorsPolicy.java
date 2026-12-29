package com.netscope.api;

import org.springframework.web.cors.CorsConfiguration;

import java.net.URI;
import java.util.Arrays;
import java.util.List;

/** Builds an exact-origin CORS policy; wildcard origins are never accepted. */
public final class ApiCorsPolicy {
    private ApiCorsPolicy() {}

    public static CorsConfiguration create(String configuredOrigins, boolean allowCredentials) {
        List<String> origins = configuredOrigins == null || configuredOrigins.isBlank()
                ? List.of()
                : Arrays.stream(configuredOrigins.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .distinct()
                .toList();
        for (String origin : origins) validateOrigin(origin);

        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(origins);
        configuration.setAllowedMethods(List.of("GET", "OPTIONS"));
        configuration.setAllowedHeaders(List.of(
                "Accept", "Authorization", "Content-Type", "Last-Event-ID", "Cache-Control"));
        configuration.setAllowCredentials(allowCredentials);
        configuration.setMaxAge(3600L);
        return configuration;
    }

    private static void validateOrigin(String origin) {
        if (origin.equals("*") || origin.contains("*")) {
            throw new IllegalArgumentException("CORS origins must be explicit; wildcard origins are not allowed");
        }
        try {
            URI uri = URI.create(origin);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null
                    || uri.getFragment() != null || (uri.getPath() != null && !uri.getPath().isEmpty())) {
                throw new IllegalArgumentException("CORS origins must be an HTTP(S) scheme and host only");
            }
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Invalid CORS origin: " + origin, exception);
        }
    }
}
