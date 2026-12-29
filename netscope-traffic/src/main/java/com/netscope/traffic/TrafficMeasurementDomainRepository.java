package com.netscope.traffic;

import java.util.List;

/** Persistence boundary for configured measurement domains. */
public interface TrafficMeasurementDomainRepository {
    void replaceAll(List<TrafficMeasurementDomain> domains);
    List<TrafficMeasurementDomain> findAll();
}
