package com.voltcanary.ingestion.adapter.modbus;

import com.voltcanary.common.business.source.ModbusByteOrder;
import com.voltcanary.common.business.source.ModbusWordOrder;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class ModbusRegisterValueMapper {

    Map<String, Object> map(List<ModbusRegisterMapping> mappings, List<ModbusReadResult> results) {
        Map<ModbusReadRequest, int[]> byRequest = new LinkedHashMap<>();
        for (ModbusReadResult result : results) {
            byRequest.put(result.request(), result.registers());
        }
        Map<String, Object> metrics = new LinkedHashMap<>();
        for (ModbusRegisterMapping mapping : mappings) {
            ModbusReadRequest request = new ModbusReadRequest(
                mapping.function(),
                mapping.address(),
                mapping.dataType().registerCount()
            );
            int[] registers = byRequest.get(request);
            if (registers == null) {
                throw new IllegalStateException(
                    "Missing Modbus TCP read result for metric " + mapping.metric()
                );
            }
            metrics.put(mapping.metric(), decode(mapping, registers));
        }
        return Map.copyOf(metrics);
    }

    private Object decode(ModbusRegisterMapping mapping, int[] registers) {
        if (registers.length != mapping.dataType().registerCount()) {
            throw new IllegalStateException(
                "Unexpected Modbus TCP register count for metric " + mapping.metric()
            );
        }
        return switch (mapping.dataType()) {
            case INT16 -> scale((short) register(registers[0], mapping), mapping);
            case UINT16 -> scale(register(registers[0], mapping), mapping);
            case INT32 -> scale((int) unsigned32(registers, mapping), mapping);
            case UINT32 -> scale(unsigned32(registers, mapping), mapping);
            case FLOAT32 -> scale(
                Float.intBitsToFloat((int) unsigned32(registers, mapping)),
                mapping
            );
        };
    }

    private Number scale(double value, ModbusRegisterMapping mapping) {
        double scaled = value * mapping.scale() + mapping.offset();
        if (!Double.isFinite(scaled)) {
            throw new IllegalArgumentException(mapping.metric());
        }
        if (Math.rint(scaled) == scaled && scaled <= Long.MAX_VALUE && scaled >= Long.MIN_VALUE) {
            return (long) scaled;
        }
        return scaled;
    }

    private long unsigned32(int[] registers, ModbusRegisterMapping mapping) {
        int high = mapping.wordOrder() == ModbusWordOrder.LITTLE_ENDIAN ? 1 : 0;
        int low = 1 - high;
        return (
            ((long) register(registers[high], mapping) << Short.SIZE) |
            register(registers[low], mapping)
        );
    }

    private int register(int value, ModbusRegisterMapping mapping) {
        short word = (short) value;
        if (mapping.byteOrder() == ModbusByteOrder.LITTLE_ENDIAN) {
            word = Short.reverseBytes(word);
        }
        return Short.toUnsignedInt(word);
    }
}
