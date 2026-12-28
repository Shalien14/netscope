package com.netscope.monitoring;

@FunctionalInterface
public interface DnsHealthProbe {

    DnsHealthMeasurement measure() throws Exception;
}
