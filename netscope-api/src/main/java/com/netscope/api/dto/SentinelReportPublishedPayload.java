package com.netscope.api.dto;

/** Payload of a {@code sentinel.report.published} server-sent event. */
public record SentinelReportPublishedPayload(long reportId, int findingCount) {}
