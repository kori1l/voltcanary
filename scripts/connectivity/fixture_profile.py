"""Wire profile shared by the host driver and the isolated equipment fixtures."""
from enum import Enum


class Protocol(str, Enum):
    REST = "REST"
    HTTP_POLLING = "HTTP_POLLING"
    MQTT = "MQTT"
    MODBUS_TCP = "MODBUS_TCP"
    OPC_UA = "OPC_UA"

    def __str__(self):
        return self.value


METRIC = "activePowerW"
BASELINE_W = 301
RECOVERED_W = 413
SPIKE_W = 1405


class FixtureAction(str, Enum):
    RESTART_BROKER = "RESTART_FIXTURE_BROKER"
    STOP_SUBSCRIBER = "STOP_FIXTURE_SUBSCRIBER"
    START_SUBSCRIBER = "START_FIXTURE_SUBSCRIBER"
