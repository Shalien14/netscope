package com.netscope.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.netscope.discovery.NetScopeRuntime;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Builds the single shared SSE delivery/heartbeat service for the web application. */
@Configuration(proxyBeanMethods = false)
public class SseConfiguration {
    @Bean(destroyMethod = "close")
    SseEventStreamService sseEventStreamService(
            NetScopeRuntime runtime,
            ObjectMapper objectMapper,
            @Value("${netscope.api.sse.heartbeat-interval-millis:15000}")
            long heartbeatIntervalMillis,
            @Value("${netscope.api.sse.timeout-millis:1800000}")
            long timeoutMillis,
            @Value("${netscope.api.sse.delivery-threads:4}")
            int deliveryThreads,
            @Value("${netscope.api.sse.delivery-queue-capacity:256}")
            int deliveryQueueCapacity,
            @Value("${netscope.api.sse.connection-queue-capacity:64}")
            int connectionQueueCapacity) {
        return new SseEventStreamService(
                runtime::eventHub,
                objectMapper,
                heartbeatIntervalMillis,
                timeoutMillis,
                deliveryThreads,
                deliveryQueueCapacity,
                connectionQueueCapacity);
    }
}
