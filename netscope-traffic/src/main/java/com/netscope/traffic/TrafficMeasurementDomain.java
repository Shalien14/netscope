package com.netscope.traffic;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Objects;

/** Immutable description of the traffic visible to one source at one observation point. */
public record TrafficMeasurementDomain(
        String domainId,
        String networkId,
        String segmentId,
        String sourceId,
        String observationPoint,
        List<String> addressScopes,
        TrafficCounterDirection direction,
        TrafficSourceScope measurementScope,
        boolean downstreamBehindNat,
        boolean identityCorrelatable
) {
    public TrafficMeasurementDomain(String domainId, String networkId, String segmentId, String sourceId,
            String observationPoint, List<String> addressScopes, TrafficCounterDirection direction,
            TrafficSourceScope measurementScope) {
        this(domainId, networkId, segmentId, sourceId, observationPoint, addressScopes, direction,
                measurementScope, false, true);
    }
    public TrafficMeasurementDomain {
        requireText(domainId, "domainId");
        requireText(networkId, "networkId");
        requireText(segmentId, "segmentId");
        requireText(sourceId, "sourceId");
        requireText(observationPoint, "observationPoint");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(measurementScope, "measurementScope");
        addressScopes = addressScopes == null ? List.of() : addressScopes.stream()
                .map(TrafficMeasurementDomain::normalizeCidr).distinct().sorted().toList();
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name + " must not be blank");
    }

    private static String normalizeCidr(String input) {
        if (input == null || input.isBlank()) throw new IllegalArgumentException("address scope must not be blank");
        String value = input.trim();
        int slash = value.indexOf('/');
        if (slash <= 0 || slash == value.length() - 1) throw new IllegalArgumentException("address scope must be CIDR");
        String address = value.substring(0, slash);
        int prefix;
        try { prefix = Integer.parseInt(value.substring(slash + 1)); }
        catch (NumberFormatException exception) { throw new IllegalArgumentException("invalid CIDR prefix", exception); }
        if (!(address.matches("[0-9.]+") || address.matches("[0-9a-fA-F:]+"))) {
            throw new IllegalArgumentException("address scope must use a numeric IPv4 or IPv6 address");
        }
        try {
            int bits = InetAddress.getByName(address).getAddress().length * 8;
            if (prefix < 0 || prefix > bits) throw new IllegalArgumentException("CIDR prefix outside address width");
        } catch (UnknownHostException exception) {
            throw new IllegalArgumentException("invalid address scope", exception);
        }
        return address.toLowerCase(java.util.Locale.ROOT) + "/" + prefix;
    }
}
