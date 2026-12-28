package com.netscope.monitoring;

@FunctionalInterface
public interface InternetHealthProbe {

    HealthProbeResult measure() throws Exception;
}
