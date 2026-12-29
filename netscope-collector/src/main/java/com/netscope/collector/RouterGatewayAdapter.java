package com.netscope.collector;

import java.time.Instant;

/** Common extension point for independently implemented router and gateway integrations. */
public interface RouterGatewayAdapter extends TrafficSourceAdapter {
    RouterGatewayAdapterMetadata metadata();

    RouterGatewayCapabilities declaredCapabilities();

    RouterGatewayConnection connect(RouterGatewayConnectionConfig configuration,
            RouterGatewayCredentials credentials, Instant attemptedAt) throws RouterGatewayConnectionException;

    RouterGatewayCapabilityDetection detectCapabilities(RouterGatewayConnection connection,
            Instant detectedAt) throws RouterGatewayConnectionException;
}
