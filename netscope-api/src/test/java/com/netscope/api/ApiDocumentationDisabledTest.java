package com.netscope.api;

import com.netscope.discovery.NetScopeRuntime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "netscope.api.openapi.enabled=false")
@AutoConfigureMockMvc
class ApiDocumentationDisabledTest {
    @Autowired MockMvc mvc;
    @MockitoBean NetScopeRuntime runtime;

    @Test
    void disablingDocumentationRemovesDocsEndpoints() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isNotFound());
    }
}
