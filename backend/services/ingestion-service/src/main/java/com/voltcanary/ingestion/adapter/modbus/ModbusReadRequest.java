package com.voltcanary.ingestion.adapter.modbus;

import com.voltcanary.common.business.source.ModbusRegisterFunction;

record ModbusReadRequest(ModbusRegisterFunction function, int address, int quantity) {}
