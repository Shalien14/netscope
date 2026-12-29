package com.netscope.collector;

import com.netscope.traffic.TrafficCounterDirection;
import com.netscope.traffic.TrafficMeasurementDomain;
import com.netscope.traffic.TrafficSourceScope;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Parser for explicitly configured traffic coverage domains. */
public final class TrafficDomainConfiguration {
    public static final String DOMAINS_PROPERTY = "netscope.traffic.domains";
    public static final String EXPECTED_SEGMENTS_PROPERTY = "netscope.traffic.expected-segments";
    private TrafficDomainConfiguration() {}

    /** Entries: id|network|segment|source|observation|direction|scope|cidr,cidr;... */
    public static List<TrafficMeasurementDomain> fromSystemProperties() {
        String raw = System.getProperty(DOMAINS_PROPERTY);
        if (raw == null || raw.isBlank()) return List.of();
        return Arrays.stream(raw.split(";"))
                .filter(entry -> !entry.isBlank())
                .map(TrafficDomainConfiguration::parseDomain).toList();
    }

    public static Set<String> expectedSegments() {
        String raw = System.getProperty(EXPECTED_SEGMENTS_PROPERTY, "");
        return Arrays.stream(raw.split(",")).map(String::trim).filter(value -> !value.isEmpty()).collect(Collectors.toUnmodifiableSet());
    }

    private static TrafficMeasurementDomain parseDomain(String entry) {
        String[] fields = entry.trim().split("\\|", -1);
        if (fields.length != 8 && fields.length != 10) throw new IllegalArgumentException("traffic domain must have 8 or 10 pipe-separated fields");
        try {
            List<String> scopes = fields[7].isBlank() ? List.of() : Arrays.stream(fields[7].split(",")).map(String::trim).toList();
            return new TrafficMeasurementDomain(fields[0], fields[1], fields[2], fields[3], fields[4], scopes,
                    TrafficCounterDirection.valueOf(fields[5].trim().toUpperCase(java.util.Locale.ROOT)),
                    TrafficSourceScope.valueOf(fields[6].trim().toUpperCase(java.util.Locale.ROOT)),
                    fields.length == 10 && parseBoolean(fields[8]),
                    fields.length != 10 || parseBoolean(fields[9]));
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("invalid traffic domain configuration: " + entry, exception);
        }
    }

    private static boolean parseBoolean(String value) {
        if ("true".equalsIgnoreCase(value.trim())) return true;
        if ("false".equalsIgnoreCase(value.trim())) return false;
        throw new IllegalArgumentException("domain NAT and identity flags must be true or false");
    }
}
