package com.netscope.core.discovery;

import com.netscope.core.model.DeviceObservation;
import com.netscope.core.model.DeviceRecord;

import java.util.List;

public interface DeviceRegistry {

    DeviceRecord register(DeviceObservation observation);

    List<DeviceRecord> getAllDevices();

}

