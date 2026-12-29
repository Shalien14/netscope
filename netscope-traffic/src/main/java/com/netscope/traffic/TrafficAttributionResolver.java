package com.netscope.traffic;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Resolves raw per-counter address evidence to a NetScope device using only bindings whose
 * validity covers the complete measured interval. Unreliable, missing, conflicting, or
 * unknown-device evidence is preserved as an explicit unattributed reason.
 */
public final class TrafficAttributionResolver {

    public TrafficAttributionResult resolve(
            TrafficSource source,
            TrafficCounterSnapshot snapshot,
            Instant intervalStart,
            Instant intervalEnd,
            List<TrafficAddressBinding> candidateBindings,
            Set<UUID> knownDeviceIds) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(intervalStart, "intervalStart");
        Objects.requireNonNull(intervalEnd, "intervalEnd");
        Objects.requireNonNull(candidateBindings, "candidateBindings");
        Objects.requireNonNull(knownDeviceIds, "knownDeviceIds");

        if (source.scope() != TrafficSourceScope.DEVICE_ACCOUNTING
                || !source.capabilities().perDevice()) {
            return TrafficAttributionResult.unattributed(TrafficUnattributedReason.NO_BINDING,
                    MeasurementConfidence.UNKNOWN, "source does not provide per-device accounting");
        }

        String ip = TrafficCounterSnapshot.normalizeIp(snapshot.ipAddress());
        String mac = TrafficCounterSnapshot.normalizeMac(snapshot.macAddress());
        UUID configuredDeviceId = snapshot.configuredDeviceId();
        boolean conflict = false;
        Map<UUID, List<TrafficAddressBinding>> byDevice = new LinkedHashMap<>();

        for (TrafficAddressBinding binding : candidateBindings) {
            if (!binding.covers(intervalStart, intervalEnd)) continue;
            if (configuredDeviceId != null) {
                if (!binding.deviceId().equals(configuredDeviceId)) {
                    if (binding.method() == AttributionMethod.STATIC_CONFIG
                            && evidenceMatches(binding, ip, mac)) {
                        conflict = true;
                    }
                    continue;
                }
                if (binding.method() != AttributionMethod.STATIC_CONFIG) continue;
                if (!compatible(binding, ip, mac)) {
                    conflict = true;
                    continue;
                }
                byDevice.computeIfAbsent(binding.deviceId(), ignored -> new ArrayList<>()).add(binding);
            } else {
                if (ip == null && mac == null) continue;
                if (!evidenceMatches(binding, ip, mac)) {
                    if (looksConflicting(binding, ip, mac)) conflict = true;
                    continue;
                }
                byDevice.computeIfAbsent(binding.deviceId(), ignored -> new ArrayList<>()).add(binding);
            }
        }

        if (byDevice.isEmpty()) {
            TrafficUnattributedReason reason = conflict
                    ? TrafficUnattributedReason.CONFLICTING_BINDING
                    : TrafficUnattributedReason.NO_BINDING;
            return TrafficAttributionResult.unattributed(reason, MeasurementConfidence.UNKNOWN,
                    conflict ? "address evidence conflicted with bindings" : "no binding covers the measured interval");
        }
        if (byDevice.size() > 1) {
            return TrafficAttributionResult.unattributed(TrafficUnattributedReason.CONFLICTING_BINDING,
                    MeasurementConfidence.UNKNOWN, "multiple devices have bindings for the measured identity");
        }
        Map.Entry<UUID, List<TrafficAddressBinding>> entry = byDevice.entrySet().iterator().next();
        UUID deviceId = entry.getKey();
        if (!knownDeviceIds.contains(deviceId)) {
            return TrafficAttributionResult.unattributed(TrafficUnattributedReason.NO_DEVICE_MATCH,
                    MeasurementConfidence.UNKNOWN, "binding references a device that is not in the device registry");
        }
        TrafficAddressBinding best = chooseBest(entry.getValue());
        if (!best.confidence().isReliableForAttribution()) {
            return TrafficAttributionResult.unattributed(TrafficUnattributedReason.LOW_CONFIDENCE,
                    best.confidence(), "matching binding confidence is below the reliable attribution threshold");
        }
        return TrafficAttributionResult.attributed(deviceId, best.method(), best.confidence());
    }

    private TrafficAddressBinding chooseBest(List<TrafficAddressBinding> bindings) {
        TrafficAddressBinding best = bindings.getFirst();
        for (TrafficAddressBinding candidate : bindings) {
            if (candidate.confidence().rank() > best.confidence().rank()) {
                best = candidate;
            } else if (candidate.confidence().rank() == best.confidence().rank()
                    && candidate.method() == AttributionMethod.STATIC_CONFIG
                    && best.method() != AttributionMethod.STATIC_CONFIG) {
                best = candidate;
            }
        }
        return best;
    }

    private boolean compatible(TrafficAddressBinding binding, String ip, String mac) {
        if (ip != null && binding.ipAddress() != null && !ip.equalsIgnoreCase(binding.ipAddress())) return false;
        if (mac != null && binding.macAddress() != null && !mac.equalsIgnoreCase(binding.macAddress())) return false;
        return true;
    }

    private boolean evidenceMatches(TrafficAddressBinding binding, String ip, String mac) {
        String bindingIp = binding.ipAddress();
        String bindingMac = binding.macAddress();
        boolean ipPair = ip != null && bindingIp != null && ip.equalsIgnoreCase(bindingIp);
        boolean macPair = mac != null && bindingMac != null && mac.equalsIgnoreCase(bindingMac);
        if (binding.method() == AttributionMethod.STATIC_CONFIG) {
            if (!compatible(binding, ip, mac)) return false;
            return ipPair || macPair;
        }
        if (bindingMac == null) {
            // IP-only bindings are intentionally matched so they can be reported as LOW_CONFIDENCE
            // rather than silently disappearing.
            return ipPair;
        }
        if (!macPair) return false;
        if (ip != null && bindingIp != null && !ip.equalsIgnoreCase(bindingIp)) return false;
        return true;
    }

    private boolean looksConflicting(TrafficAddressBinding binding, String ip, String mac) {
        if (ip == null || mac == null || binding.ipAddress() == null || binding.macAddress() == null) {
            return false;
        }
        return ip.equalsIgnoreCase(binding.ipAddress()) && !mac.equalsIgnoreCase(binding.macAddress());
    }
}
