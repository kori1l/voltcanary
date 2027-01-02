package com.voltcanary.dashboard.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.servlet.config.annotation.AsyncSupportConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class DashboardAsyncConfiguration implements WebMvcConfigurer {

    @Bean
    public ThreadPoolTaskExecutor dashboardStreamExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(6);
        executor.setQueueCapacity(24);
        executor.setThreadNamePrefix("dashboard-stream-");
        executor.setTaskDecorator(DashboardAsyncConfiguration::inRequestLanguage);
        return executor;
    }

    /** A stream is written after the request thread is released, so it has to keep the language. */
    private static Runnable inRequestLanguage(Runnable task) {
        var language = LocaleContextHolder.getLocaleContext();
        return () -> {
            LocaleContextHolder.setLocaleContext(language);
            try {
                task.run();
            } finally {
                LocaleContextHolder.resetLocaleContext();
            }
        };
    }

    @Override
    public void configureAsyncSupport(AsyncSupportConfigurer configurer) {
        configurer.setTaskExecutor(dashboardStreamExecutor()).setDefaultTimeout(10000);
    }
}
