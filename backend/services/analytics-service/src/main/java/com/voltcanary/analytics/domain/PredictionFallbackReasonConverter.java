package com.voltcanary.analytics.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** Preserves stored empty/no-fallback values and rejects unsupported reason codes. */
@Converter
public final class PredictionFallbackReasonConverter
    implements AttributeConverter<PredictionFallbackReason, String>
{

    @Override
    public String convertToDatabaseColumn(PredictionFallbackReason value) {
        return value == null ? null : value.wireValue();
    }

    @Override
    public PredictionFallbackReason convertToEntityAttribute(String value) {
        return value == null ? null : PredictionFallbackReason.fromWire(value);
    }
}
