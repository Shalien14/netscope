package com.netscope.api;

import com.netscope.discovery.InProcessNetScopeEventHub;
import com.netscope.discovery.NetScopeRuntime;
import com.netscope.monitoring.DeviceStatus;
import com.netscope.monitoring.DeviceStatusChangedEvent;
import com.netscope.monitoring.SentinelReportPublishedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.mvc.throw-exception-if-no-handler-found=true",
        "spring.web.resources.add-mappings=false",
        "netscope.api.sse.heartbeat-interval-millis=50"
})
@AutoConfigureMockMvc
class EventStreamApiTest {
    private static final Instant OCCURRED_AT = Instant.parse("2026-01-01T12:00:00Z");
    private static final UUID DEVICE_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000020");

    @Autowired MockMvc mvc;
    @Autowired SseEventStreamService streamService;
    @MockitoBean NetScopeRuntime runtime;
    private InProcessNetScopeEventHub hub;

    @BeforeEach
    void setUp() {
        hub = new InProcessNetScopeEventHub(3, 8);
        given(runtime.eventHub()).willReturn(hub);
    }

    @AfterEach
    void tearDown() throws Exception {
        hub.close();
        awaitTrue(() -> streamService.activeConnectionCount() == 0);
    }

    @Test
    void streamsNamedEventsWithHubIdsAndVersionedEnvelopes() throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/events")
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isOk())
                .andExpect(request().asyncStarted())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE,
                        containsString(MediaType.TEXT_EVENT_STREAM_VALUE)))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache"))
                .andExpect(header().string("X-Accel-Buffering", "no"))
                .andReturn();

        awaitContent(result, ":connected\n\n");
        hub.publish(new DeviceStatusChangedEvent(
                UUID.randomUUID(), OCCURRED_AT, DEVICE_ID, DeviceStatus.ONLINE,
                DeviceStatus.SUSPECTED_OFFLINE, 1, OCCURRED_AT.plusSeconds(1)));
        hub.publish(new SentinelReportPublishedEvent(
                UUID.randomUUID(), OCCURRED_AT.plusSeconds(2), 42L, 3));

        String body = awaitContent(result, "\"reportId\":42");
        assertTrue(body.contains("id:1\nevent:device.status.changed\ndata:"));
        assertTrue(body.contains("id:2\nevent:sentinel.report.published\ndata:"));
        assertTrue(body.contains("\"version\":1"));
        assertTrue(body.contains("\"type\":\"device.status.changed\""));
        assertTrue(body.contains("\"sequence\":1"));
        assertTrue(body.contains("\"previousStatus\":\"ONLINE\""));
        assertTrue(body.contains("\"currentStatus\":\"SUSPECTED_OFFLINE\""));
        assertTrue(body.contains("\"findingCount\":3"));
        assertTrue(body.contains("\"occurredAt\":\"2026-01-01T12:00:00Z\""));
    }

    @Test
    void replaysRetainedEventsAndEmitsExplicitResyncWhenCursorIsUnavailable() throws Exception {
        for (int i = 1; i <= 5; i++) {
            hub.publish(deviceEvent(i));
        }

        MvcResult replay = mvc.perform(get("/api/v1/events")
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .header("Last-Event-ID", "2"))
                .andExpect(status().isOk())
                .andExpect(request().asyncStarted())
                .andReturn();
        awaitContent(replay, ":connected\n\n");
        String replayBody = awaitContent(replay, "id:4\nevent:device.status.changed");
        assertTrue(replayBody.contains("id:3\nevent:device.status.changed"));
        assertTrue(replayBody.contains("\"sequence\":3"));
        assertFalse(replayBody.contains("id:1\nevent:"));
        assertFalse(replayBody.contains("id:2\nevent:"));

        hub.publish(deviceEvent(6));
        replayBody = awaitContent(replay, "id:6\nevent:device.status.changed");
        assertTrue(replayBody.contains("\"sequence\":6"));

        MvcResult resync = mvc.perform(get("/api/v1/events")
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .header("Last-Event-ID", "0"))
                .andExpect(status().isOk())
                .andExpect(request().asyncStarted())
                .andReturn();
        awaitContent(resync, ":connected\n\n");
        String resyncBody = awaitContent(resync, "event:resync.required");
        assertTrue(resyncBody.contains("id:6\nevent:resync.required\ndata:"));
        assertTrue(resyncBody.contains("\"type\":\"resync.required\""));
        assertTrue(resyncBody.contains("\"reason\":\"REPLAY_UNAVAILABLE\""));
        assertTrue(resyncBody.contains("\"requestedLastEventId\":0"));
        assertTrue(resyncBody.contains("\"oldestRetainedSequence\":4"));
        assertTrue(resyncBody.contains("\"latestSequence\":6"));

        hub.publish(deviceEvent(7));
        resyncBody = awaitContent(resync, "id:7\nevent:device.status.changed");
        assertTrue(resyncBody.contains("\"sequence\":7"));
    }

    @Test
    void invalidLastEventIdReturnsJsonBadRequestEvenForSseRequests() throws Exception {
        for (String cursor : new String[]{"abc", "-1", "1.5", "999999999999999999999"}) {
            mvc.perform(get("/api/v1/events")
                            .accept(MediaType.TEXT_EVENT_STREAM)
                            .header("Last-Event-ID", cursor))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
    }

    @Test
    void closedOrMissingHubReturnsJsonServiceUnavailable() throws Exception {
        hub.close();
        mvc.perform(get("/api/v1/events").accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("EVENT_STREAM_UNAVAILABLE"));

        given(runtime.eventHub()).willReturn(null);
        mvc.perform(get("/api/v1/events").accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("EVENT_STREAM_UNAVAILABLE"));
    }

    private static DeviceStatusChangedEvent deviceEvent(int index) {
        return new DeviceStatusChangedEvent(
                UUID.randomUUID(), OCCURRED_AT.plusSeconds(index), DEVICE_ID,
                DeviceStatus.ONLINE, DeviceStatus.SUSPECTED_OFFLINE, 1,
                OCCURRED_AT.plusSeconds(index));
    }

    private static String awaitContent(MvcResult result, String expected) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        String body = "";
        while (System.nanoTime() < deadline) {
            body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
            if (body.contains(expected)) {
                return body;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("response never contained " + expected + "; body=" + body);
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
