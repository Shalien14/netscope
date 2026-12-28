package com.netscope.monitoring;

@FunctionalInterface
public interface LocalNetworkHealthProbe {

    HealthProbeResult measure() throws Exception;
}
