"""Compare captured model inputs and outputs within the same turn."""

import hashlib
import json
from enum import Enum
from pathlib import Path


class Comparison(str, Enum):
    COMPARED = "COMPARED"
    MISSING_PARENT = "MISSING_PARENT"
    MISSING_CAPTURE = "MISSING_CAPTURE"


def decoded(value):
    if not isinstance(value, str):
        return value
    try:
        parsed = json.loads(value)
    except ValueError:
        return value
    return parsed if isinstance(parsed, (dict, list)) else value


def capture(reference, response=False):
    if not reference or not Path(reference).is_file():
        return None
    data = Path(reference).read_bytes()
    try:
        value = json.loads(data)
    except ValueError:
        value = data.decode("utf-8", errors="replace")
    if response and isinstance(value, dict) and isinstance(value.get("choices"), list):
        value = [{"message": item.get("message"), "finish_reason": item.get("finish_reason")}
                 for item in value["choices"]]
    return {"reference": reference, "sha256": hashlib.sha256(data).hexdigest(), "value": value}


def changes(before, after, path=""):
    before, after = decoded(before), decoded(after)
    if type(before) is type(after) and before == after:
        return []
    if isinstance(before, dict) and isinstance(after, dict):
        result = []
        for key in sorted(before.keys() | after.keys()):
            child = f"{path}/{key.replace('~', '~0').replace('/', '~1')}"
            if key in before and key in after:
                result.extend(changes(before[key], after[key], child))
            elif key in before:
                result.append({"path": child, "before": before[key]})
            else:
                result.append({"path": child, "after": after[key]})
        return result
    if isinstance(before, list) and isinstance(after, list):
        result = []
        for index in range(max(len(before), len(after))):
            child = f"{path}/{index}"
            if index < min(len(before), len(after)):
                result.extend(changes(before[index], after[index], child))
            elif index < len(before):
                result.append({"path": child, "before": before[index]})
            else:
                result.append({"path": child, "after": after[index]})
        return result
    return [{"path": path, "before": before, "after": after}]


def retry_diffs(calls, same_lane):
    previous = {}
    seen = {}
    comparisons = []
    for call in calls:
        call_id = call["callId"]
        lane = same_lane(call)
        parent_id = call.get("retryOfCallId")
        if call.get("repair") is True:
            parent = seen.get(parent_id) if parent_id else previous.get(lane)
            result = {"retryCallId": call_id, "previousCallId": parent["callId"] if parent else parent_id,
                      "explicitParent": bool(parent_id), "status": Comparison.MISSING_PARENT}
            comparisons.append(result)
            if parent:
                result["status"] = Comparison.COMPARED
                for item in ("request", "response"):
                    key = f"{item}Reference"
                    before = capture(parent.get(key), response=item == "response")
                    after = capture(call.get(key), response=item == "response")
                    if before is None or after is None:
                        result["status"] = Comparison.MISSING_CAPTURE
                    result[item] = {"before": {k: v for k, v in before.items() if k != "value"} if before else None,
                                    "after": {k: v for k, v in after.items() if k != "value"} if after else None,
                                    "changes": changes(before["value"], after["value"]) if before and after else None}
        seen[call_id] = call
        if lane is not None:
            previous[lane] = call
    return comparisons
