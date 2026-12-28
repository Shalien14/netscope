package com.netscope.monitoring;

import java.util.List;

@FunctionalInterface
interface SentinelRule {
    List<DiagnosticFinding> evaluate(DiagnosticContext context);
}
