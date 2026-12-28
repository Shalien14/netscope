package com.netscope.monitoring;

import com.netscope.core.model.DeviceRecord;

/** Performs one reachability check for a known device. */
@FunctionalInterface
public interface DeviceProbe {

    boolean isReachable(DeviceRecord device) throws Exception;
}
