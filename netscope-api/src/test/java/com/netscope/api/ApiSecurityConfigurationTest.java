package com.netscope.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

class ApiSecurityConfigurationTest {
    @Test
    void corsOnlyAllowsExplicitHttpOriginsAndReadOnlyMethods() {
        org.junit.jupiter.api.Assertions.assertTrue(ApiCorsPolicy.create("", false)
                .getAllowedOrigins().isEmpty());
        var policy = ApiCorsPolicy.create("https://console.example.test, http://localhost:3000", true);
        org.junit.jupiter.api.Assertions.assertEquals(
                java.util.List.of("GET", "OPTIONS"), policy.getAllowedMethods());
        org.junit.jupiter.api.Assertions.assertEquals(
                java.util.List.of("https://console.example.test", "http://localhost:3000"),
                policy.getAllowedOrigins());
        org.junit.jupiter.api.Assertions.assertTrue(policy.getAllowCredentials());
        assertThrows(IllegalArgumentException.class, () -> ApiCorsPolicy.create("*", false));
        assertThrows(IllegalArgumentException.class, () -> ApiCorsPolicy.create("https://example.test/path", false));
    }

    @Test
    void nonLoopbackDeploymentRequiresExplicitRemoteModeTlsAndCredentials() {
        assertThrows(IllegalStateException.class,
                () -> ApiDeploymentGuard.validate("0.0.0.0", false, false, "", ""));
        assertThrows(IllegalStateException.class,
                () -> ApiDeploymentGuard.validate("0.0.0.0", true, false, "api", "secret"));
        assertThrows(IllegalStateException.class,
                () -> ApiDeploymentGuard.validate("0.0.0.0", true, true, "", ""));
        ApiDeploymentGuard.validate("127.0.0.1", false, false, "", "");
    }
}
