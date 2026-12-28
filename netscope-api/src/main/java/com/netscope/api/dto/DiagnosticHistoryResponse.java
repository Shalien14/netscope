package com.netscope.api.dto;

import java.util.List;

public record DiagnosticHistoryResponse(int limit, int count,
                                        List<DiagnosticReportResponse> reports) {}
