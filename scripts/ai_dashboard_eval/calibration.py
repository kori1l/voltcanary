"""False acceptance and rejection of an evaluator, measured against independent labels.

Reads a JSON array; makes no model call. Each observation is one first-pass candidate:
{"caseId", "evaluator", "label", "labelSource", "verdict", "attempt"}.
"""
from collections import defaultdict
from enum import Enum
import json
from pathlib import Path
import sys

FIRST_ATTEMPT = 1


class Label(str, Enum):
    """What an independent reviewer says about the candidate."""
    CORRECT = "CORRECT"
    WRONG = "WRONG"


class LabelSource(str, Enum):
    """A model that wrote or assessed the candidate can never supply its label."""
    HUMAN = "HUMAN"
    HELD_OUT_CORPUS = "HELD_OUT_CORPUS"


class Verdict(str, Enum):
    ACCEPTED = "ACCEPTED"
    REJECTED = "REJECTED"
    UNCERTAIN = "UNCERTAIN"


class Evaluator(str, Enum):
    STRUCTURAL_VERIFIER = "STRUCTURAL_VERIFIER"
    MODEL_ASSESSMENT = "MODEL_ASSESSMENT"


def rate(part, whole):
    return {"count": part, "of": whole, "rate": part / whole if whole else None}


def calibrate(observations):
    """Repaired attempts are counted apart, so a repair never becomes a first-pass success."""
    counts = defaultdict(lambda: defaultdict(int))
    repaired = defaultdict(int)
    seen = set()
    for item in observations:
        evaluator, label = Evaluator(item["evaluator"]), Label(item["label"])
        verdict, attempt = Verdict(item["verdict"]), item["attempt"]
        LabelSource(item["labelSource"])
        if type(attempt) is not int or attempt < FIRST_ATTEMPT:
            raise ValueError(f"Attempt must count from {FIRST_ATTEMPT}: {item['caseId']}")
        key = (evaluator, item["caseId"], attempt)
        if key in seen:
            raise ValueError(f"Duplicate observation: {item['caseId']}")
        seen.add(key)
        if attempt > FIRST_ATTEMPT:
            repaired[evaluator] += 1
            continue
        counts[evaluator][label, verdict] += 1
    report = {}
    for evaluator in sorted({key[0] for key in seen}):
        found = counts[evaluator]
        wrong = sum(found[Label.WRONG, verdict] for verdict in Verdict)
        correct = sum(found[Label.CORRECT, verdict] for verdict in Verdict)
        uncertain = sum(found[label, Verdict.UNCERTAIN] for label in Label)
        report[evaluator.value] = {
            "falseAcceptance": rate(found[Label.WRONG, Verdict.ACCEPTED], wrong),
            "falseRejection": rate(found[Label.CORRECT, Verdict.REJECTED], correct),
            "uncertain": rate(uncertain, wrong + correct),
            "repairedNotScored": repaired[evaluator],
        }
    return report


if __name__ == "__main__":
    print(json.dumps(calibrate(json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))), indent=2))
