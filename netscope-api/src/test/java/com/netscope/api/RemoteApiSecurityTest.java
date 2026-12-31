package com.netscope.api;

import com.netscope.discovery.NetScopeRuntime;
import com.netscope.discovery.NetScopeRuntimeStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "netscope.api.remote-access-enabled=true",
        "netscope.api.username=test-api",
        "netscope.api.password=test-secret",
        "netscope.api.cors.allowed-origins=https://console.example.test"
})
@AutoConfigureMockMvc
class RemoteApiSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean NetScopeRuntime runtime;

    @Test
    void remoteApiRequiresCredentialsAndProtectsOpenApi() throws Exception {
        when(runtime.managementStatus()).thenReturn(new NetScopeRuntimeStatus(
                NetScopeRuntimeStatus.State.RUNNING, Instant.now(), Instant.now(), true,
                "NetScope runtime is operational."));
        mvc.perform(get("/api/v1/system")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/system").with(httpBasic("test-api", "test-secret")))
                .andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isUnauthorized());
    }

    @Test
    void remoteEventStreamRequiresAuthenticationAndForbidsAuthenticatedClients() throws Exception {
        mvc.perform(get("/api/v1/events").accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE,
                        containsString("Basic")));

        mvc.perform(get("/api/v1/events").accept(MediaType.TEXT_EVENT_STREAM)
                        .with(httpBasic("test-api", "test-secret")))
                .andExpect(status().isForbidden())
                .andExpect(request().asyncNotStarted())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("EVENT_STREAM_UNAVAILABLE"))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE,
                        containsString(MediaType.APPLICATION_JSON_VALUE)));
        verify(runtime, never()).eventHub();

        mvc.perform(get("/api/v1/events").accept(MediaType.TEXT_EVENT_STREAM)
                        .header("Last-Event-ID", "not-a-cursor")
                        .with(httpBasic("test-api", "test-secret")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
    }

    @Test
    void remoteCorsPreflightAllowsReplayHeadersForEventStream() throws Exception {
        mvc.perform(options("/api/v1/events")
                        .header("Origin", "https://console.example.test")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers",
                                "Last-Event-ID, Cache-Control, Accept"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin",
                        "https://console.example.test"))
                .andExpect(header().string("Access-Control-Allow-Headers",
                        containsString("Last-Event-ID")))
                .andExpect(header().string("Access-Control-Allow-Headers",
                        containsString("Cache-Control")));
    }

    @Test
    void configuredCorsOriginIsEchoedAndUnknownOriginIsNotAllowed() throws Exception {
        mvc.perform(options("/api/v1/system")
                        .header("Origin", "https://console.example.test")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://console.example.test"));
        mvc.perform(options("/api/v1/system")
                        .header("Origin", "https://unlisted.example.test")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }
}
