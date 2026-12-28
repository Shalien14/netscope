package com.netscope.api;

import com.netscope.discovery.NetScopeRuntime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
        mvc.perform(get("/api/v1/system")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/system").with(httpBasic("test-api", "test-secret")))
                .andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isUnauthorized());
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
