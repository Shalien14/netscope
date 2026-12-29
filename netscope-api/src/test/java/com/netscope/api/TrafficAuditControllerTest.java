package com.netscope.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.netscope.api.dto.TrafficAuditPageResponse;
import com.netscope.discovery.NetScopeRuntime;
import com.netscope.traffic.TrafficAttributionDecisionRepository;
import com.netscope.traffic.TrafficAuditService;
import com.netscope.traffic.TrafficCounterDirection;
import com.netscope.traffic.TrafficSourceSelectionDecision;
import com.netscope.traffic.TrafficSourceSelectionRepository;
import com.netscope.traffic.TrafficSourceSelectionRejection;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class TrafficAuditControllerTest {
    private static final Instant SNAPSHOT = Instant.parse("2026-01-07T12:00:00Z");

    @Test
    void returnsStablePaginatedSourceSelectionPageAndDetail() {
        var attribution = mock(TrafficAttributionDecisionRepository.class);
        var selection = mock(TrafficSourceSelectionRepository.class);
        var decision = new TrafficSourceSelectionDecision("domain-1", TrafficCounterDirection.BOTH,
                "router", "selected authoritative source", SNAPSHOT.minusSeconds(60), SNAPSHOT,
                List.of(new TrafficSourceSelectionRejection("interface-1", "overlap")), SNAPSHOT);
        when(selection.findSourceSelectionHistory("domain-1", 1, 3, SNAPSHOT)).thenReturn(List.of(decision));
        when(selection.findSourceSelectionDecision(7)).thenReturn(Optional.of(decision));
        var runtime = mock(NetScopeRuntime.class);
        when(runtime.trafficAuditService()).thenReturn(new TrafficAuditService(attribution, selection));
        var controller = new TrafficController(runtime);

        @SuppressWarnings("unchecked")
        TrafficAuditPageResponse<Object> page = (TrafficAuditPageResponse<Object>) controller.sourceSelectionDecisions(
                "domain-1", null, "1", "2", SNAPSHOT.toString());
        assertEquals(1, page.items().size());
        assertEquals(1, page.page());
        assertEquals(2, page.pageSize());
        assertTrue(!page.hasMore());
        assertEquals(7L, controller.sourceSelectionDecision("7").decisionId());
    }

    @Test
    void validatesPageParametersAndUsesEstablishedMissingDecisionFailure() {
        var runtime = mock(NetScopeRuntime.class);
        var attribution = mock(TrafficAttributionDecisionRepository.class);
        var selection = mock(TrafficSourceSelectionRepository.class);
        when(runtime.trafficAuditService()).thenReturn(new TrafficAuditService(attribution, selection));
        var controller = new TrafficController(runtime);
        assertThrows(IllegalArgumentException.class, () -> controller.attributionDecisions(null, "0", "10", null));
        assertThrows(IllegalArgumentException.class, () -> controller.attributionDecisions(null, "1", "101", null));
        assertThrows(IllegalArgumentException.class, () -> controller.sourceSelectionDecision("not-an-id"));
        assertThrows(com.netscope.api.ApiResourceNotFoundException.class, () -> controller.sourceSelectionDecision("8"));
    }

    @Test
    void auditMapperRedactsSensitiveText() {
        var decision = new TrafficSourceSelectionDecision("domain-1", TrafficCounterDirection.BOTH,
                "router", "request token=super-secret password=hunter2", SNAPSHOT, SNAPSHOT,
                List.of(new TrafficSourceSelectionRejection("backup", "Authorization: Bearer fake-token")), SNAPSHOT);
        var response = TrafficResponseMapper.selection(decision, 9);
        String rendered = response.selectionReason() + response.rejectedSources();
        assertTrue(!rendered.contains("super-secret"));
        assertTrue(!rendered.contains("hunter2"));
        assertTrue(!rendered.contains("fake-token"));
        assertTrue(rendered.contains("REDACTED"));
    }

    @Test
    void auditMapperRedactsStructuredUrlsAndHeaderForms() {
        var decision = new TrafficSourceSelectionDecision("domain-1", TrafficCounterDirection.BOTH,
                "router", "{\"token\":\"json-token\",\"password\":\"json-password\"} " +
                "https://router.example/api?api_key=url-key&secret=url-secret Authorization=Bearer header-token",
                SNAPSHOT, SNAPSHOT, List.of(new TrafficSourceSelectionRejection(
                        "backup", "Bearer bare-token password: plain-password")), SNAPSHOT);
        var response = TrafficResponseMapper.selection(decision, 9);
        String rendered = response.selectionReason() + response.rejectedSources();
        assertTrue(!rendered.contains("json-token"));
        assertTrue(!rendered.contains("json-password"));
        assertTrue(!rendered.contains("url-key"));
        assertTrue(!rendered.contains("url-secret"));
        assertTrue(!rendered.contains("header-token"));
        assertTrue(!rendered.contains("bare-token"));
        assertTrue(!rendered.contains("plain-password"));
    }
}
