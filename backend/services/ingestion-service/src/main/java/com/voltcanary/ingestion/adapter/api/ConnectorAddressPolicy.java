package com.voltcanary.ingestion.adapter.api;

/** Decides whether a customer-supplied host may be contacted. Called before each connection. */
@FunctionalInterface
public interface ConnectorAddressPolicy {
    void require(String host);
}
