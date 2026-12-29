package com.netscope.collector;

/** An adapter-owned read-only connection. Implementations must release transport resources on close. */
public interface RouterGatewayConnection extends AutoCloseable {
    RouterGatewayAdapterMetadata adapterMetadata();

    boolean isOpen();

    @Override
    void close();
}
