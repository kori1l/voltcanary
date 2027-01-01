package com.voltcanary.ingestion.adapter.opcua;

import com.voltcanary.common.business.source.ConnectorProfile.OpcValue;
import java.math.BigDecimal;
import java.math.BigInteger;
import org.eclipse.milo.opcua.stack.core.types.builtin.Variant;
import org.springframework.stereotype.Component;

@Component
public class OpcUaValueMapper {

    private static final BigInteger MAX_UINT64 = BigInteger.ONE.shiftLeft(Long.SIZE).subtract(
        BigInteger.ONE
    );

    Object map(OpcUaNodeMapping mapping, Object value) {
        if (value == null) {
            throw new IllegalArgumentException(
                "OPC UA node value for " + mapping.metric() + " must not be null"
            );
        }
        Object unwrapped = value instanceof Variant variant ? variant.getValue() : value;
        if (unwrapped instanceof Number number) {
            double scaled = number.doubleValue() * mapping.scale() + mapping.offset();
            if (!Double.isFinite(scaled)) {
                throw new IllegalArgumentException("scale");
            }
            return switch (mapping.dataType()) {
                case INT16 -> integer(mapping, number, Short.MIN_VALUE, Short.MAX_VALUE);
                case INT32 -> integer(mapping, number, Integer.MIN_VALUE, Integer.MAX_VALUE);
                case INT64 -> integer(mapping, number, Long.MIN_VALUE, Long.MAX_VALUE);
                case UINT16 -> integer(mapping, number, 0, Short.toUnsignedInt((short) -1));
                case UINT32 -> integer(mapping, number, 0, Integer.toUnsignedLong(-1));
                case UINT64 -> integer(mapping, number, 0, MAX_UINT64);
                case AUTO, FLOAT, DOUBLE -> scaled;
                case BOOLEAN, STRING -> throw new IllegalArgumentException("dataType");
            };
        }
        if (
            (unwrapped instanceof Boolean && mapping.dataType() == OpcValue.BOOLEAN) ||
            (unwrapped instanceof String && mapping.dataType() == OpcValue.STRING) ||
            (mapping.dataType() == OpcValue.AUTO &&
                (unwrapped instanceof Boolean || unwrapped instanceof String))
        ) {
            return unwrapped;
        }
        throw new IllegalArgumentException(
            "Unsupported OPC UA value type for metric " + mapping.metric()
        );
    }

    private Number integer(OpcUaNodeMapping mapping, Number number, long min, Number max) {
        BigDecimal raw = new BigDecimal(number.toString());
        if (
            raw.stripTrailingZeros().scale() > 0 ||
            raw.compareTo(BigDecimal.valueOf(min)) < 0 ||
            raw.compareTo(new BigDecimal(max.toString())) > 0
        ) {
            throw new IllegalArgumentException("dataType");
        }
        BigDecimal result = raw
            .multiply(BigDecimal.valueOf(mapping.scale()))
            .add(BigDecimal.valueOf(mapping.offset()))
            .stripTrailingZeros();
        if (result.scale() > 0) {
            return result;
        }
        BigInteger whole = result.toBigIntegerExact();
        if (whole.bitLength() < Long.SIZE) {
            return whole.longValueExact();
        }
        return whole;
    }
}
