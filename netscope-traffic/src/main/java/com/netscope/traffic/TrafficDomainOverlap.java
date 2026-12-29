package com.netscope.traffic;

import java.util.Objects;

/** Identifies two configured domains that may observe the same packets. */
public record TrafficDomainOverlap(String firstDomainId, String secondDomainId, String reason) {
    public TrafficDomainOverlap {
        Objects.requireNonNull(firstDomainId, "firstDomainId");
        Objects.requireNonNull(secondDomainId, "secondDomainId");
        Objects.requireNonNull(reason, "reason");
        if (firstDomainId.equals(secondDomainId)) throw new IllegalArgumentException("overlap requires two domains");
    }
}
