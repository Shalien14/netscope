package com.netscope.core.discovery;

import com.netscope.core.model.Device;

import java.io.IOException;
import java.util.List;

public interface DeviceDiscovery {

    List<Device> discoverDevices() throws IOException;

}
