package com.netscope.monitoring;

/** Transport-neutral destination for events produced by monitoring. */
@FunctionalInterface
public interface NetScopeEventPublisher {

    void publish(NetScopeEvent event);
}
