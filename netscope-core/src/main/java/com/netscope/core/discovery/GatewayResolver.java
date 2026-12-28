package com.netscope.core.discovery;

import com.netscope.core.model.GatewayInfo;

import java.io.IOException;
import java.util.Optional;

public interface GatewayResolver {

    Optional<GatewayInfo> detectDefaultGateway() throws IOException;

}
