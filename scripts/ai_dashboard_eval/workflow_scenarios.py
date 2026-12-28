"""Named workflow coverage and its deterministic provider call budget."""
from enum import Enum


class Scenario(str, Enum):
    DEVICE = "device"
    MAPPING = "mapping"
    TABLE = "table"
    SOURCE = "source"
    CHAIN = "chain"
    SIMULATOR = "simulator"
    RULES = "rules"
    READ_ONLY = "read-only"
    LATEST_READ = "latest-read"
    DASHBOARD_DISCOVERY = "dashboard-discovery"
    DEVICE_SWITCH = "device-switch"
    UNDO = "undo"
    WIDGET_EDIT = "widget-edit"
    REFINEMENT = "refinement"


def scenario_set(names: list[str]) -> frozenset[Scenario]:
    scenarios = {Scenario(name) for name in names}
    if Scenario.SOURCE in scenarios:
        scenarios.add(Scenario.DEVICE)
    if {Scenario.UNDO, Scenario.WIDGET_EDIT} <= scenarios:
        raise ValueError("Run undo and widget-edit scenarios separately")
    return frozenset(scenarios)


def call_budget(scenarios: frozenset[Scenario]) -> int:
    extra_calls = {
        Scenario.UNDO: 2, Scenario.WIDGET_EDIT: 2, Scenario.REFINEMENT: 2,
        Scenario.SOURCE: 2, Scenario.DEVICE_SWITCH: 4, Scenario.MAPPING: 2,
        Scenario.TABLE: 2, Scenario.CHAIN: 4, Scenario.SIMULATOR: 8,
        Scenario.RULES: 6, Scenario.READ_ONLY: 2, Scenario.LATEST_READ: 3,
        Scenario.DASHBOARD_DISCOVERY: 5, Scenario.DEVICE: 0,
    }
    return 22 + sum(extra_calls[scenario] for scenario in scenarios)
