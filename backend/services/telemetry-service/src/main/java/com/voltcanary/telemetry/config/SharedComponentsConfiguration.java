package com.voltcanary.telemetry.config;

import com.voltcanary.common.web.DeviceHistoryDeletionController;
import com.voltcanary.common.web.ProcessedEventService;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** Parts of the shared module that this service runs. Tests of one web layer do not load them. */
@Configuration(proxyBeanMethods = false)
@Import({ DeviceHistoryDeletionController.class, ProcessedEventService.class })
public class SharedComponentsConfiguration {}
