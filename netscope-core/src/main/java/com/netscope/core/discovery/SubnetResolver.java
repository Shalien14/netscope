package com.netscope.core.discovery;

import com.netscope.core.model.LocalSubnet;

import java.io.IOException;
import java.util.Optional;

public interface SubnetResolver {

    Optional<LocalSubnet> resolveSubnet(String interfaceName)
            throws IOException;

}
