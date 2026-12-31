package com.voltcanary.analytics;

import com.voltcanary.analytics.config.AnalyticsInternalProperties;
import com.voltcanary.common.test.IsolatedTestEnvironment;

/** Settings of clients that a test creates without a Spring context. */
final class InternalPropertiesFixture {

    private InternalPropertiesFixture() {}

    static AnalyticsInternalProperties internalProperties() {
        var properties = new AnalyticsInternalProperties();
        properties.setServiceToken(IsolatedTestEnvironment.INTERNAL_TOKEN);
        return properties;
    }
}
