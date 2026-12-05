package com.voltcanary.analytics.config;

import com.voltcanary.analytics.domain.MlLifecycleFilter;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

/** Admits closed lifecycle query values before invoking application services. */
@Component
public final class MlLifecycleFilterConverter implements Converter<String, MlLifecycleFilter> {

    @Override
    public MlLifecycleFilter convert(String value) {
        return MlLifecycleFilter.parse(value);
    }
}
