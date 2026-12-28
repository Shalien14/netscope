package com.netscope.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record DiagnosticEvidenceResponse(String source, String observation, Instant observedAt) {}
