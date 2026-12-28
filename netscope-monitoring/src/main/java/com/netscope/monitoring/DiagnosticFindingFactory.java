package com.netscope.monitoring;

import java.time.Instant;
import java.util.List;

final class DiagnosticFindingFactory {
    private DiagnosticFindingFactory() { }

    static DiagnosticFinding finding(
            String id,
            DiagnosticCategory category,
            DiagnosticSeverity severity,
            DiagnosticConfidence confidence,
            String title,
            String explanation,
            List<DiagnosticEvidence> evidence,
            String nextAction,
            DiagnosticContext context) {
        return new DiagnosticFinding(id, category, severity, confidence, title,
                explanation, evidence, nextAction, context.detectedAt());
    }

    static DiagnosticEvidence evidence(DiagnosticContext context, String source, String observation) {
        return new DiagnosticEvidence(source, observation, context.detectedAt());
    }

    static DiagnosticEvidence evidenceAt(Instant at, String source, String observation) {
        return new DiagnosticEvidence(source, observation, at);
    }
}
