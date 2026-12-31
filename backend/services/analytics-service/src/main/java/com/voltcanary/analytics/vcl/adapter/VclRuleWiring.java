package com.voltcanary.analytics.vcl.adapter;

import com.voltcanary.analytics.config.AnalyticsDownstreamProperties;
import com.voltcanary.common.web.ConfigurableOwnerReads;
import com.voltcanary.vcl.VclCompiler;
import com.voltcanary.vcl.VclParser;
import com.voltcanary.vcl.VclRegistry;
import com.voltcanary.vcl.VclUnits;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/** The language tools and owner clients that all rule adapters share. */
@Configuration
class VclRuleWiring {

    static final String ALERT_OWNER_READS = "alertOwnerReads";
    static final String DEVICE_OWNER_READS = "deviceOwnerReads";

    @Bean
    VclParser vclParser() {
        return new VclParser();
    }

    @Bean
    VclCompiler vclCompiler(VclParser parser) {
        return new VclCompiler(new VclRegistry(parser), VclUnits.standard());
    }

    @Bean(ALERT_OWNER_READS)
    ConfigurableOwnerReads alertOwnerReads(
        RestClient.Builder builder,
        AnalyticsDownstreamProperties properties
    ) {
        return ownerReads(builder, properties.getAlertService());
    }

    @Bean(DEVICE_OWNER_READS)
    ConfigurableOwnerReads deviceOwnerReads(
        RestClient.Builder builder,
        AnalyticsDownstreamProperties properties
    ) {
        return ownerReads(builder, properties.getDeviceService());
    }

    private static ConfigurableOwnerReads ownerReads(
        RestClient.Builder builder,
        AnalyticsDownstreamProperties.DownstreamService owner
    ) {
        return new ConfigurableOwnerReads(builder, owner.getBaseUrl(), owner.getTimeout());
    }
}
