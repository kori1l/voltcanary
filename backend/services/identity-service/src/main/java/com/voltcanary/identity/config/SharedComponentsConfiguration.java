package com.voltcanary.identity.config;

import com.voltcanary.common.web.SchedulerLockService;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** Parts of the shared module that this service runs. Tests of one web layer do not load them. */
@Configuration(proxyBeanMethods = false)
@Import(SchedulerLockService.class)
public class SharedComponentsConfiguration {}
