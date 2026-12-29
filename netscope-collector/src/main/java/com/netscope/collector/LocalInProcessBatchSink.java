package com.netscope.collector;

import com.netscope.traffic.TrafficAccountingService;
import com.netscope.traffic.TrafficCollectionBatch;

import java.util.Objects;

/** Delivers collector batches directly to the in-process traffic accounting service. */
public final class LocalInProcessBatchSink implements TrafficBatchSink {
    private final TrafficAccountingService accountingService;

    public LocalInProcessBatchSink(TrafficAccountingService accountingService) {
        this.accountingService = Objects.requireNonNull(accountingService, "accountingService");
    }

    @Override
    public void accept(TrafficCollectionBatch batch) {
        accountingService.recordBatch(batch);
    }
}
