package com.voltcanary.analytics.config;

import com.voltcanary.common.web.DeviceHistoryDeletionController;
import com.voltcanary.common.web.ProcessedEventService;
import com.voltcanary.common.web.SchedulerLockService;
import com.voltcanary.common.web.VclWorkerIdentityProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** Parts of the shared module that this service runs. Tests of one web layer do not load them. */
@Configuration(proxyBeanMethods = false)
@Import({
    DeviceHistoryDeletionController.class,
    ProcessedEventService.class,
    SchedulerLockService.class,
    VclWorkerIdentityProperties.class,
})
public class SharedComponentsConfiguration {}
