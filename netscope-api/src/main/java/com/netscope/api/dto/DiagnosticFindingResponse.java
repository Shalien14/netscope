package com.netscope.api.dto;

import com.netscope.monitoring.DiagnosticCategory;
import com.netscope.monitoring.DiagnosticConfidence;
import com.netscope.monitoring.DiagnosticSeverity;
import java.time.Instant;
import java.util.List;

public record DiagnosticFindingResponse(String id, DiagnosticCategory category,
                                        DiagnosticSeverity severity,
                                        DiagnosticConfidence confidence, String title,
                                        String explanation,
                                        List<DiagnosticEvidenceResponse> supportingEvidence,
                                        String recommendedNextAction, Instant detectedAt) {}
