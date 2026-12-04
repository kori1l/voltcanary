package com.voltcanary.common.events.telemetry;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

/** Exact supported symbols of the variable language; aliases retain their wire spelling. */
public enum VariableUnit {
    NONE(""),
    CELSIUS("C"),
    CELSIUS_SYMBOL("°C"),
    FAHRENHEIT("F"),
    FAHRENHEIT_SYMBOL("°F"),
    KELVIN("K"),
    VOLT("V"),
    AMPERE("A"),
    WATT("W"),
    WATT_HOUR("Wh"),
    KILOWATT("kW"),
    KILOWATT_HOUR("kWh"),
    PERCENT("%"),
    RATIO("ratio"),
    SECOND("s"),
    HOUR("h"),
    KILOMETRES_PER_HOUR("km/h"),
    MILLIMETRES_PER_SECOND("mm/s"),
    DBM("dBm");

    private final String symbol;

    VariableUnit(String symbol) {
        this.symbol = symbol;
    }

    @JsonValue
    public String symbol() {
        return symbol;
    }

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static VariableUnit fromWire(String value) {
        return Arrays.stream(values())
            .filter(unit -> unit.symbol.equals(value))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Unsupported variable unit"));
    }

    public boolean isTemperature() {
        return switch (this) {
            case CELSIUS, CELSIUS_SYMBOL, FAHRENHEIT, FAHRENHEIT_SYMBOL, KELVIN -> true;
            default -> false;
        };
    }

    private VariableUnit canonical() {
        return switch (this) {
            case CELSIUS_SYMBOL -> CELSIUS;
            case FAHRENHEIT_SYMBOL -> FAHRENHEIT;
            default -> this;
        };
    }

    public boolean compatibleWith(VariableUnit other) {
        return other != null && canonical() == other.canonical();
    }
}
