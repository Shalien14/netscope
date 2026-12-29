package com.netscope.traffic;

/** Which directional counters a source exposes for one entity. */
public enum TrafficCounterDirection {
    /** Both receive (download) and transmit (upload) counters are present. */
    BOTH,
    /** Only a transmit-side (upload) counter is present; download is not measured. */
    UPLOAD,
    /** Only a receive-side (download) counter is present; upload is not measured. */
    DOWNLOAD
}
