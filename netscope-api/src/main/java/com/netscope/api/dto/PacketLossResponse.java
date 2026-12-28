package com.netscope.api.dto;

import java.time.Instant;

public record PacketLossResponse(String target, int totalProbes, int successfulProbes,
                                 int failedProbes, double lossPercentage, Instant measuredAt) {}
