package com.voltcanary.ingestion.adapter.modbus;

import com.voltcanary.common.business.source.ModbusByteOrder;
import com.voltcanary.common.business.source.ModbusDataType;
import com.voltcanary.common.business.source.ModbusRegisterFunction;
import com.voltcanary.common.business.source.ModbusWordOrder;

record ModbusRegisterMapping(
    String metric,
    ModbusRegisterFunction function,
    int address,
    ModbusDataType dataType,
    double scale,
    double offset,
    String unit,
    ModbusByteOrder byteOrder,
    ModbusWordOrder wordOrder
) {}
