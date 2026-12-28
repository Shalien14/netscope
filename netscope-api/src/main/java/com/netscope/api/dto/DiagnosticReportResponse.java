package com.netscope.api.dto;

import java.time.Instant;
import java.util.List;

public record DiagnosticReportResponse(long reportId, Instant reportTimestamp, String summary,
                                       int findingCount, List<DiagnosticFindingResponse> findings) {}
