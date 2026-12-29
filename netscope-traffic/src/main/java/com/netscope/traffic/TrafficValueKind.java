package com.netscope.traffic;

/**
 * Describes how a traffic value was obtained.
 *
 * <ul>
 *   <li>{@link #MEASURED} — a direct valid counter delta for the stated scope.</li>
 *   <li>{@link #ESTIMATED} — deliberately derived from incomplete data. Batch 1 never produces it.</li>
 *   <li>{@link #UNATTRIBUTED} — measured bytes that cannot be reliably assigned to a device.</li>
 *   <li>{@link #UNSUPPORTED} — no source/capability/visibility exists; no numeric value is produced.</li>
 * </ul>
 */
public enum TrafficValueKind {
    MEASURED,
    ESTIMATED,
    UNATTRIBUTED,
    UNSUPPORTED
}
