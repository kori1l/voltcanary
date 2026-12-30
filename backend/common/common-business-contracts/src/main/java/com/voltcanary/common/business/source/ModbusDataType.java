package com.voltcanary.common.business.source;

public enum ModbusDataType {
    INT16(1),
    UINT16(1),
    INT32(2),
    UINT32(2),
    FLOAT32(2);

    private final int registerCount;

    ModbusDataType(int registerCount) {
        this.registerCount = registerCount;
    }

    public int registerCount() {
        return registerCount;
    }
}
