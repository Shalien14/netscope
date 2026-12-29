package com.netscope.collector;

import com.netscope.traffic.TrafficCounterDirection;
import com.netscope.traffic.TrafficCounterSnapshot;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Explicit operator mapping for one named nftables counter. A binding tells NetScope which
 * counter to read, which direction it represents, and optional address/device evidence.
 */
public record NftablesCounterBinding(
        String counterName,
        TrafficCounterDirection direction,
        String ipAddress,
        String macAddress,
        UUID deviceId
) {
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9_.-]+");

    public NftablesCounterBinding {
        if (counterName == null || !SAFE_NAME.matcher(counterName).matches()) {
            throw new IllegalArgumentException("nftables counter name must match [A-Za-z0-9_.-]+");
        }
        Objects.requireNonNull(direction, "direction");
        if (direction == TrafficCounterDirection.BOTH) {
            throw new IllegalArgumentException("an nftables counter binding must be UPLOAD or DOWNLOAD");
        }
        ipAddress = TrafficCounterSnapshot.normalizeIp(ipAddress);
        macAddress = TrafficCounterSnapshot.normalizeMac(macAddress);
        if (ipAddress == null && macAddress == null) {
            throw new IllegalArgumentException("an nftables counter binding requires an IP address or MAC address");
        }
    }
}
