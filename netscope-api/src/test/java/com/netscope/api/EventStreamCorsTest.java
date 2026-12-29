package com.netscope.api;

import com.netscope.discovery.InProcessNetScopeEventHub;
import com.netscope.discovery.NetScopeRuntime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.mvc.throw-exception-if-no-handler-found=true",
        "spring.web.resources.add-mappings=false",
        "netscope.api.cors.allowed-origins=https://console.example.test",
        "netscope.api.sse.heartbeat-interval-millis=50"
})
@AutoConfigureMockMvc
class EventStreamCorsTest {
    private static final String ORIGIN = "https://console.example.test";

    @Autowired MockMvc mvc;
    @Autowired SseEventStreamService streamService;
    @MockitoBean NetScopeRuntime runtime;
    private InProcessNetScopeEventHub hub;

    @AfterEach
    void tearDown() throws Exception {
        if (hub != null) {
            hub.close();
            awaitTrue(() -> streamService.activeConnectionCount() == 0);
        }
    }

    @Test
    void preflightAllowsLastEventIdAndCacheControlHeaders() throws Exception {
        mvc.perform(options("/api/v1/events")
                        .header("Origin", ORIGIN)
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers",
                                "Last-Event-ID, Cache-Control, Accept"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", ORIGIN))
                .andExpect(header().string("Access-Control-Allow-Headers",
                        containsString("Last-Event-ID")))
                .andExpect(header().string("Access-Control-Allow-Headers",
                        containsString("Cache-Control")));
    }

    @Test
    void crossOriginEventSourceRequestReceivesAllowOriginHeader() throws Exception {
        hub = new InProcessNetScopeEventHub();
        given(runtime.eventHub()).willReturn(hub);
        mvc.perform(get("/api/v1/events")
                        .header("Origin", ORIGIN)
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isOk())
                .andExpect(request().asyncStarted())
                .andExpect(header().string("Access-Control-Allow-Origin", ORIGIN))
                .andExpect(header().string("Content-Type",
                        containsString(MediaType.TEXT_EVENT_STREAM_VALUE)));
    }

    private static void awaitTrue(java.util.function.BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(10);
        }
        assertTrue(condition.getAsBoolean(), "condition was not met in time");
    }
}
