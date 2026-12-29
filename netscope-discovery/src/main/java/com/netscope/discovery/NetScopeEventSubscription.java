package com.netscope.discovery;

/** Lifecycle handle for one hub subscriber. Closing it stops future event delivery. */
public interface NetScopeEventSubscription extends AutoCloseable {

    boolean isOpen();

    @Override
    void close();
}
