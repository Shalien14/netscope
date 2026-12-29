package com.netscope.collector;

import com.netscope.traffic.TrafficCollectionBatch;

/** Destination for completed collector cycles (in-process accounting by default). */
public interface TrafficBatchSink {
    void accept(TrafficCollectionBatch batch);
}
