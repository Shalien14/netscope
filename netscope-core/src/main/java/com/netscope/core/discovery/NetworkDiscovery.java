package com.netscope.core.discovery;

import com.netscope.core.model.NetworkInterfaceInfo;
import java.util.List;

public interface NetworkDiscovery {

    List<NetworkInterfaceInfo> discoverInterfaces();

}

