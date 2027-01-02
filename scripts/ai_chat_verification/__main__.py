"""Predeclare and grade versioned VoltCanary AI chat verification campaigns."""

import argparse
import hashlib
import json
import re
from collections import Counter
from enum import Enum
from pathlib import Path

from scripts.ai_chat_verification.collect import collect, fetch, request_ids
from scripts.ai_chat_verification.report import markdown
from scripts.ai_chat_verification.findings import Reason, Severity, execution_overlap, finding
from scripts.ai_chat_verification.retries import Comparison

CORPUS_PATH = Path(__file__).with_name("corpus-v7.json")
IMPACT_PATH = Path(__file__).with_name("impact-v7.json")
CORPUS_VERSION_PATTERN = re.compile(r"voltcanary-ai-chat-(v[0-9]+)")
TEMPLATE = re.compile(r"\{\{([A-Za-z][A-Za-z0-9]*)\}\}")
SNAPSHOT_KEYS = (
    "build", "provider", "model", "modelSettings", "profile", "embeddings",
    "accountScope", "fixtureFingerprint", "runtimeContract",
)
BUDGET_KEYS = ("maxCalls", "maxInputTokens", "maxOutputTokens", "maxElapsedSeconds")
OWNER_OUTPUT_BINDINGS = frozenset(("createdDevice", "createdSource", "createdDashboard", "createdRule"))


class Stage(str, Enum):
    TURN = "turn"
    SUBMISSION = "submission"
    CONTEXT = "context"
    MODEL_INPUT = "model_input"
    PROVIDER = "provider"
    PLANNER_VALIDATION = "planner_validation"
    STEP_VALIDATION = "step_validation"
    REPLY = "reply"
    REVIEW = "review"
    EXECUTE = "execute"
    READBACK = "readback"
    TELEMETRY = "telemetry"
    DELIVERY = "delivery"


class Result(str, Enum):
    PASS = "PASS"
    PARTIAL = "PARTIAL"
    FAIL = "FAIL"
    INCONCLUSIVE = "INCONCLUSIVE"
    NOT_REACHED = "NOT_REACHED"


class Coverage(str, Enum):
    FOCUSED = "FOCUSED"
    FULL_CORPUS = "FULL_CORPUS"


class Operator(str, Enum):
    AT_LEAST = "at_least"
    AT_MOST = "at_most"
    SAME_ITEMS = "same_items"


def load(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def write_new(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("x", encoding="utf-8") as stream:
        json.dump(value, stream, ensure_ascii=False, indent=2)
        stream.write("\n")


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def validate_corpus(corpus):
    cases = corpus["cases"]
    if not cases or len({case["id"] for case in cases}) != len(cases):
        raise ValueError("Corpus must contain distinct case IDs")
    for case in cases:
        if not case["turns"]:
            raise ValueError(f"Empty case {case['id']}")
        for turn in case["turns"]:
            checks = turn["checks"]
            stages = {Stage(check["stage"]) for check in checks}
            if not turn["text"] or not isinstance(turn["uiContext"], dict) or not stages:
                raise ValueError(f"Incomplete turn in {case['id']}")
            if turn.get("confirm") and not {Stage.EXECUTE, Stage.READBACK} <= stages:
                raise ValueError(f"Confirmed turn lacks execution and readback in {case['id']}")
            for rule in checks:
                fields = rule["expected"].keys()
                if set(rule.get("partialFields", ())) - fields or rule.get("onMismatch", {}).keys() - fields:
                    raise ValueError(f"Outcome rule targets an unknown field in {case['id']}")
                for policy in rule.get("onMismatch", {}).values():
                    branches = (policy["aboveExpected"], policy["otherwise"]) if "aboveExpected" in policy else (policy,)
                    for branch in branches:
                        Reason(branch["reason"])
                        Severity(branch["severity"])


def manifest(corpus_path, setup, selected_ids, repeats):
    corpus = load(corpus_path)
    validate_corpus(corpus)
    config = setup["configuration"]
    limits = setup["limits"]
    if any(config.get(key) is None or config[key] == "" for key in SNAPSHOT_KEYS):
        raise ValueError("Configuration snapshot is incomplete")
    if type(config["embeddings"]) is not bool:
        raise ValueError("embeddings must be a boolean")
    if any(type(limits.get(key)) is not int or limits[key] <= 0 for key in BUDGET_KEYS):
        raise ValueError("All campaign limits must be positive integers")
    cases = {case["id"]: case for case in corpus["cases"]}
    if repeats <= 0 or (selected_ids and (len(set(selected_ids)) != len(selected_ids)
                                          or set(selected_ids) - cases.keys())):
        raise ValueError("Invalid repetition count or case selection")
    selected = selected_ids or list(cases)
    for case_id in selected:
        required = set(TEMPLATE.findall(json.dumps(cases[case_id]))) - OWNER_OUTPUT_BINDINGS
        provided = setup["bindings"].get(case_id, {})
        if required - provided.keys() or (provided.keys() & OWNER_OUTPUT_BINDINGS):
            raise ValueError(f"Missing fixture bindings or preassigned owner outputs for {case_id}")
    return {
        "corpusVersion": corpus["version"], "corpusSha256": digest(corpus_path),
        "configuration": config, "limits": limits, "bindings": setup["bindings"],
        "coverage": Coverage.FOCUSED if selected_ids and set(selected_ids) != cases.keys() else Coverage.FULL_CORPUS,
        "excludedCases": [case_id for case_id in cases if case_id not in selected],
        "trials": [{"caseId": case_id, "trial": trial}
                   for case_id in selected
                   for trial in range(1, repeats + 1)],
    }


def focused_cases(corpus, impacted, failing, impact):
    if impact["corpusVersion"] != corpus["version"]:
        raise ValueError("Impact matrix does not belong to this corpus")
    known = {case["id"] for case in corpus["cases"]}
    unknown = set(impacted) - impact["areas"].keys()
    if unknown:
        raise ValueError(f"Unknown impact areas: {sorted(unknown)}")
    selected = list(dict.fromkeys([*failing, *(case for area in impacted for case in impact["areas"][area])]))
    if not selected or set(selected) - known:
        raise ValueError("Focused selection includes no cases or an unknown case")
    return selected


def render(value, bindings):
    if isinstance(value, str):
        return TEMPLATE.sub(lambda match: str(bindings[match[1]]), value)
    if isinstance(value, list):
        return [render(item, bindings) for item in value]
    if isinstance(value, dict):
        return {key: render(item, bindings) for key, item in value.items()}
    return value


def check(stage, expected, observations, requires=None, on_mismatch=None, partial_fields=()):
    rows = observations.get(stage, [])
    references = [row["reference"] for row in rows if row.get("reference")]
    if requires:
        for field, wanted in requires.items():
            values = [row["value"][field] for row in rows if row.get("reference") and field in row["value"]]
            if not values or not all(matches(value, wanted) for value in values):
                return {"stage": stage, "result": Result.INCONCLUSIVE, "expected": expected,
                        "unmetPrerequisite": field, "references": references}
    matched, mismatched = [], {}
    for field, wanted in expected.items():
        values = observed_values(stage, field, rows)
        if values and all(matches(value, wanted) for value in values):
            matched.append(field)
        elif values:
            mismatched[field] = values
    missing = sorted(expected.keys() - set(matched) - mismatched.keys())
    hard_mismatch = mismatched.keys() - set(partial_fields)
    result = (Result.FAIL if hard_mismatch else Result.INCONCLUSIVE if missing
              else Result.PARTIAL if mismatched else Result.PASS)
    return {"stage": stage, "result": result, "expected": expected, "observedMismatches": mismatched,
            "matchedFields": matched, "missing": missing, "references": references,
            "findings": [finding(field, expected[field], values, on_mismatch or {}, stage)
                         | {"references": references}
                         for field, values in mismatched.items()]}


def observed_values(stage, field, rows):
    values = []
    for row in rows:
        if not row.get("reference"):
            continue
        observation = row["value"]
        if stage == Stage.EXECUTE and field in ("overlappingExecution", "executionStepCount"):
            intervals = observation.get("executionIntervals")
            overlap = execution_overlap(intervals)
            if overlap is not None:
                values.append(overlap if field == "overlappingExecution" else len(intervals))
        elif field in observation:
            values.append(observation[field])
    return values


def matches(value, wanted):
    if isinstance(wanted, dict) and "operator" in wanted:
        operator = Operator(wanted["operator"])
        if operator == Operator.SAME_ITEMS:
            return (isinstance(value, list) and all(isinstance(item, str) for item in value)
                    and Counter(value) == Counter(wanted["value"]))
        if not is_number(value) or value < 0:
            return False
        return value >= wanted["value"] if operator == Operator.AT_LEAST else value <= wanted["value"]
    if is_number(value) and is_number(wanted):
        # Owner APIs may return the same quantity as 8 or 8.0.
        return value == wanted
    return type(value) is type(wanted) and value == wanted


def is_number(value):
    return type(value) in (int, float)


def grade_turn(spec, sample, bindings):
    if sample is None:
        return {"result": Result.NOT_REACHED, "firstPass": None, "checks": [], "failures": []}
    if any(not sample.get(key) for key in ("requestId", "conversationId", "submissionReference")):
        return {"result": Result.INCONCLUSIVE, "firstPass": None, "checks": [], "failures": [],
                "reason": "Missing durable request identity or submission evidence"}
    checks = [grade_check(item, sample.get("observations", {}), bindings) for item in spec["checks"]]
    try:
        sent = {"text": render(spec["text"], bindings), "uiContext": render(spec["uiContext"], bindings)}
    except KeyError as missing:
        checks.insert(0, {"stage": Stage.SUBMISSION, "result": Result.INCONCLUSIVE,
                          "missingBindings": [missing.args[0]]})
    else:
        if any(sample.get(key) != value for key, value in sent.items()):
            checks.insert(0, {"stage": Stage.SUBMISSION, "result": Result.FAIL,
                              "expected": sent, "actual": {key: sample.get(key) for key in sent}})
    calls = sample.get("calls", [])
    failures = [call for call in calls if call.get("errorCode")]
    terminal = sample.get("terminalFailure")
    if terminal and terminal.get("reference") and terminal.get("code"):
        stage = Stage(terminal["stage"])
        checks.append({"stage": stage, "result": Result.FAIL, "findings": [
            {"stage": stage, "reason": Reason.EXECUTION_ERROR if stage == Stage.EXECUTE else Reason.TURN_ERROR,
             "severity": Severity.MAJOR, "code": terminal["code"], "references": [terminal["reference"]]}
        ]})
    comparisons = sample.get("retryComparisons", [])
    first_observations = sample.get("firstPlannerObservations", {})
    first_planner_checks = [
        grade_check(item, first_observations, bindings)
        for item in spec["checks"] if item["stage"] in first_observations
    ]
    first_planner_failed = any(item["result"] == Result.FAIL for item in first_planner_checks)
    compared = {item["retryCallId"] for item in comparisons if item["status"] == Comparison.COMPARED}
    wire_complete = sample.get("accountingComplete") is True and all(
        call.get("callId") and all(call.get(key) and Path(call[key]).is_file()
                                   for key in ("requestReference", "responseReference"))
        and (call.get("repair") is not True or call["callId"] in compared)
        for call in calls
    )
    result = aggregate(item["result"] for item in checks)
    if result != Result.PASS:
        first_pass = False if result in (Result.FAIL, Result.PARTIAL) or failures else None
    elif failures or first_planner_failed or any(call.get("repair") is True for call in calls):
        first_pass = False
    elif wire_complete:
        first_pass = True
    else:
        first_pass = None
    return {"result": result, "firstPass": first_pass, "checks": checks, "failures": failures,
            "findings": [item for check in checks for item in check.get("findings", [])],
            "wireEvidenceComplete": wire_complete, "retryComparisons": comparisons,
            "firstPlannerChecks": first_planner_checks,
            "calls": calls, "requestId": sample["requestId"], "conversationId": sample["conversationId"]}


def grade_check(item, observations, bindings):
    stage = Stage(item["stage"])
    missing, expected = set(), {}
    for field, value in item["expected"].items():
        try:
            expected[field] = render(value, bindings)
        except KeyError as unbound:
            missing.add(unbound.args[0])
    try:
        requires = render(item.get("requires"), bindings)
    except KeyError as unbound:
        return {"stage": stage, "result": Result.INCONCLUSIVE, "missingBindings": [unbound.args[0]]}
    result = check(stage, expected, observations, requires, item.get("onMismatch"), item.get("partialFields", ()))
    if missing:
        result["missingBindings"] = sorted(missing)
        result["result"] = aggregate((result["result"], Result.INCONCLUSIVE))
    return result


def aggregate(results):
    counts = Counter(results)
    for result in (Result.FAIL, Result.INCONCLUSIVE, Result.NOT_REACHED, Result.PARTIAL):
        if counts[result]:
            return result
    return Result.PASS


def grade(corpus_path, preflight, evidence):
    if preflight["corpusSha256"] != digest(corpus_path):
        raise ValueError("Corpus differs from preflight")
    if evidence["configuration"] != preflight["configuration"]:
        raise ValueError("Observed configuration differs from preflight")
    cases = {case["id"]: case for case in load(corpus_path)["cases"]}
    expected = {(trial["caseId"], trial["trial"]) for trial in preflight["trials"]}
    actual = {(trial["caseId"], trial["trial"]): trial for trial in evidence["trials"]}
    if len(actual) != len(evidence["trials"]) or actual.keys() - expected:
        raise ValueError("Duplicate or undeclared trials")
    trials = []
    used_conversations, used_requests = set(), set()
    for declared in preflight["trials"]:
        case_id, repetition = declared["caseId"], declared["trial"]
        spec = cases[case_id]["turns"]
        trial = actual.get((case_id, repetition), {})
        samples = trial.get("turns", [])
        if any("turnNumber" in item for item in samples) and not all("turnNumber" in item for item in samples):
            raise ValueError(f"Mixed explicit and implicit turn numbers in {case_id}/{repetition}")
        indexed = {item.get("turnNumber", i): item for i, item in enumerate(samples, 1)}
        if len(indexed) != len(samples) or any(type(n) is not int or not 1 <= n <= len(spec) for n in indexed):
            raise ValueError(f"Unexpected or duplicate turn numbers in {case_id}/{repetition}")
        fixtures = preflight["bindings"].get(case_id, {})
        outputs = trial.get("outputBindings", {})
        if outputs.keys() - OWNER_OUTPUT_BINDINGS:
            raise ValueError(f"Unknown owner output in {case_id}/{repetition}")
        conversations = {item["conversationId"] for item in samples if item.get("conversationId")}
        requests = {item["requestId"] for item in samples if item.get("requestId")}
        if len(conversations) > 1 or conversations & used_conversations or requests & used_requests:
            raise ValueError(f"Conversation or request identity changed or reused in {case_id}/{repetition}")
        if len(requests) != sum(bool(item.get("requestId")) for item in samples):
            raise ValueError(f"Duplicate request in {case_id}/{repetition}")
        used_conversations.update(conversations)
        used_requests.update(requests)
        graded = [grade_turn(turn, indexed.get(n), fixtures | outputs) | {"turnNumber": n}
                  for n, turn in enumerate(spec, 1)]
        trials.append(declared | {"result": aggregate(turn["result"] for turn in graded), "turns": graded})
    counts = Counter(trial["result"] for trial in trials)
    passed = sum(turn["firstPass"] is True for trial in trials for turn in trial["turns"])
    unknown = sum(turn["firstPass"] is None for trial in trials for turn in trial["turns"])
    recovered = sum(turn["result"] == Result.PASS and turn["firstPass"] is False
                    for trial in trials for turn in trial["turns"])
    first_trials = sum(all(turn["firstPass"] is True for turn in trial["turns"]) for trial in trials)
    recovered_trials = sum(trial["result"] == Result.PASS and
                           all(turn["firstPass"] is not None for turn in trial["turns"]) and
                           any(turn["firstPass"] is False for turn in trial["turns"]) for trial in trials)
    accounting = budget(preflight["limits"], evidence)
    evidence_quality = Result.INCONCLUSIVE if any(
        turn["result"] in (Result.PASS, Result.PARTIAL) and not turn.get("wireEvidenceComplete")
        for trial in trials for turn in trial["turns"]
    ) else Result.PASS
    result = aggregate([accounting["result"], evidence_quality, *(trial["result"] for trial in trials)])
    findings = [item for trial in trials for turn in trial["turns"] for item in turn.get("findings", [])]
    return {"manifest": preflight, "result": result, "budget": accounting,
            "captureEvidence": evidence_quality,
            "trialCount": len(trials), "outcomes": dict(counts),
            "findingsBySeverity": dict(Counter(item["severity"] for item in findings)),
            "findingsByStage": dict(Counter(item["stage"] for item in findings)),
            "findingsByReason": dict(Counter(item["reason"] for item in findings)),
            "firstPassTrials": first_trials, "recoveredTrials": recovered_trials,
            "finalPassedTrials": counts[Result.PASS],
            "firstPassTurns": passed, "firstPassUnknownTurns": unknown,
            "recoveredTurns": recovered, "trials": trials}


def budget(limits, evidence):
    turns = [turn for trial in evidence["trials"] for turn in trial.get("turns", [])]
    calls = [call for turn in turns for call in turn.get("calls", [])]
    if len({call.get("callId") for call in calls}) != len(calls) or any(not call.get("callId") for call in calls):
        raise ValueError("Duplicate or missing model call IDs")
    elapsed = evidence.get("elapsedSeconds")
    if elapsed is not None and (type(elapsed) not in (int, float) or elapsed < 0):
        raise ValueError("Elapsed seconds must be a non-negative number")
    observed = {"maxCalls": len(calls), "maxElapsedSeconds": elapsed}
    for limit, field in (("maxInputTokens", "inputTokens"), ("maxOutputTokens", "outputTokens")):
        values = [(call.get("usage") or {}).get(field) for call in calls]
        observed[limit] = sum(values) if all(type(value) is int and value >= 0 for value in values) else None
    exceeded = [key for key, value in observed.items() if value is not None and value > limits[key]]
    known = bool(turns) and all(turn.get("accountingComplete") is True for turn in turns)
    complete = known and all(value is not None for value in observed.values())
    result = Result.FAIL if exceeded else Result.PASS if complete else Result.INCONCLUSIVE
    return {"result": result, "observed": observed, "exceeded": exceeded}


def differences(left, right):
    fields = ("corpusVersion", "corpusSha256", "configuration", "limits", "bindings", "trials")
    changes = {}
    for field in fields:
        if field == "configuration":
            for key in left[field].keys() | right[field].keys():
                if left[field].get(key) != right[field].get(key):
                    changes[f"configuration.{key}"] = [left[field].get(key), right[field].get(key)]
        elif left.get(field) != right.get(field):
            changes[field] = [left.get(field), right.get(field)]
    return changes


def report_turns(corpus_path, preflight, evidence):
    if preflight["corpusSha256"] != digest(corpus_path):
        raise ValueError("Corpus differs from preflight")
    specs = {case["id"]: case["turns"] for case in load(corpus_path)["cases"]}
    supplied = {(item["caseId"], item["trial"]): item for item in evidence["trials"]}
    declared = {(item["caseId"], item["trial"]) for item in preflight["trials"]}
    if len(supplied) != len(evidence["trials"]) or supplied.keys() - declared:
        raise ValueError("Duplicate or undeclared evidence trials")
    expanded = []
    for item in preflight["trials"]:
        case_id = item["caseId"]
        trial = supplied.get((case_id, item["trial"]), {})
        bindings = preflight["bindings"].get(case_id, {}) | trial.get("outputBindings", {})
        observed = trial.get("turns", [])
        indexed = {turn.get("turnNumber", n): turn for n, turn in enumerate(observed, 1)}
        if len(indexed) != len(observed) or any(n not in range(1, len(specs[case_id]) + 1) for n in indexed):
            raise ValueError("Duplicate or undeclared evidence turns")
        rows = []
        for number, turn in enumerate(specs[case_id], 1):
            if number in indexed:
                rows.append(indexed[number] | {"turnNumber": number})
                continue
            try:
                text = render(turn["text"], bindings)
            except KeyError:
                text = turn["text"]
            rows.append({"turnNumber": number, "plannedText": text,
                         "agentVerdict": {"final": Result.NOT_REACHED}})
        expanded.append(item | {"turns": rows})
    return expanded


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--corpus", type=Path, default=CORPUS_PATH)
    actions = parser.add_subparsers(dest="action", required=True)
    actions.add_parser("list")
    prepare = actions.add_parser("preflight")
    prepare.add_argument("--setup", type=Path, required=True)
    prepare.add_argument("--cases", nargs="+")
    prepare.add_argument("--impact", nargs="+", help="Areas affected by a fix; add their control cases")
    prepare.add_argument("--failing", nargs="+", default=[], help="Cases that originally exposed the issue")
    prepare.add_argument("--repeats", type=int, required=True)
    prepare.add_argument("--out", type=Path, required=True)
    evaluate = actions.add_parser("grade")
    evaluate.add_argument("--manifest", type=Path, required=True)
    evaluate.add_argument("--evidence", type=Path, required=True)
    evaluate.add_argument("--out", type=Path, required=True)
    collect_args = actions.add_parser("collect")
    collect_args.add_argument("--index", type=Path, required=True)
    collect_args.add_argument("--wire", type=Path, required=True)
    collect_args.add_argument("--compose-file", type=Path, action="append", default=[])
    collect_args.add_argument("--out", type=Path, required=True)
    report_args = actions.add_parser("report")
    report_args.add_argument("--manifest", type=Path, required=True)
    report_args.add_argument("--evidence", type=Path, required=True)
    report_args.add_argument("--out", type=Path, required=True)
    compare = actions.add_parser("compare")
    compare.add_argument("left", type=Path)
    compare.add_argument("right", type=Path)
    args = parser.parse_args()
    if args.action == "list":
        corpus = load(args.corpus)
        validate_corpus(corpus)
        print(json.dumps({"version": corpus["version"], "cases": [
            {"id": case["id"], "description": case["description"], "turnCount": len(case["turns"])}
            for case in corpus["cases"]
        ]}, ensure_ascii=False, indent=2))
    elif args.action == "preflight":
        if args.cases and (args.impact or args.failing):
            parser.error("--cases and impact selection are mutually exclusive")
        selected = args.cases
        if args.impact or args.failing:
            corpus = load(args.corpus)
            version = CORPUS_VERSION_PATTERN.fullmatch(corpus["version"])
            if not version:
                parser.error("Invalid corpus version for impact selection")
            impact_path = IMPACT_PATH.with_name(f"impact-{version[1]}.json")
            if not impact_path.is_file():
                parser.error(f"No impact matrix for {corpus['version']}")
            selected = focused_cases(corpus, args.impact or [], args.failing, load(impact_path))
        result = manifest(args.corpus, load(args.setup), selected, args.repeats)
        if args.impact or args.failing:
            result["selection"] = {"originalFailures": args.failing, "impactedAreas": args.impact or []}
        write_new(args.out, result)
    elif args.action == "grade":
        report = grade(args.corpus, load(args.manifest), load(args.evidence))
        write_new(args.out, report)
        return int(report["result"] != Result.PASS)
    elif args.action == "collect":
        index = load(args.index)
        ids = request_ids(index)
        from scripts.docker_lease import lease
        with lease("ai-chat-collect"):
            write_new(args.out, collect(index, args.wire, fetch(ids, args.compose_file)))
    elif args.action == "report":
        evidence = load(args.evidence)
        evidence["manifest"] = load(args.manifest)
        evidence["trials"] = report_turns(args.corpus, evidence["manifest"], evidence)
        body = markdown(evidence, args.out.parent)
        args.out.parent.mkdir(parents=True, exist_ok=True)
        with args.out.open("x", encoding="utf-8") as stream:
            stream.write(body)
    else:
        changes = differences(load(args.left), load(args.right))
        print(json.dumps(changes, ensure_ascii=False, indent=2))
        return int(bool(changes))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
