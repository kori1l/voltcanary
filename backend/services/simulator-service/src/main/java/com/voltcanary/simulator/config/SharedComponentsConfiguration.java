package com.voltcanary.simulator.config;

import com.voltcanary.common.web.DeviceHistoryDeletionController;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** Parts of the shared module that this service runs. Tests of one web layer do not load them. */
@Configuration(proxyBeanMethods = false)
@Import(DeviceHistoryDeletionController.class)
public class SharedComponentsConfiguration {}
