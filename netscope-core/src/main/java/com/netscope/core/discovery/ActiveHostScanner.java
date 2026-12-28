package com.netscope.core.discovery;

import com.netscope.core.model.HostProbeResult;
import com.netscope.core.model.LocalSubnet;

import java.io.IOException;
import java.util.List;

public interface ActiveHostScanner {

    List<HostProbeResult> scan(LocalSubnet subnet)
            throws IOException;

}

