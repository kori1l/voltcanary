package com.voltcanary.analytics.config;

import com.voltcanary.analytics.domain.MlLifecycleAction;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

/** Uses the same normalization and closed domain set for HTTP query parameters. */
@Component
public final class MlLifecycleActionConverter implements Converter<String, MlLifecycleAction> {

    @Override
    public MlLifecycleAction convert(String value) {
        return MlLifecycleAction.parse(value);
    }
}
