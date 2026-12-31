import unittest

from .calibration import Evaluator, Label, LabelSource, Verdict, calibrate


def observed(case, label, verdict, **extra):
    return {"caseId": case, "evaluator": Evaluator.MODEL_ASSESSMENT.value, "label": label.value,
            "labelSource": LabelSource.HUMAN.value, "verdict": verdict.value, "attempt": 1, **extra}


class CalibrationTests(unittest.TestCase):
    def test_rates_use_only_the_candidates_they_describe(self):
        report = calibrate([
            observed("a", Label.WRONG, Verdict.ACCEPTED), observed("b", Label.WRONG, Verdict.REJECTED),
            observed("c", Label.WRONG, Verdict.UNCERTAIN), observed("d", Label.WRONG, Verdict.REJECTED),
            observed("e", Label.CORRECT, Verdict.REJECTED), observed("f", Label.CORRECT, Verdict.ACCEPTED),
        ])["MODEL_ASSESSMENT"]
        self.assertEqual({"count": 1, "of": 4, "rate": 0.25}, report["falseAcceptance"])
        self.assertEqual({"count": 1, "of": 2, "rate": 0.5}, report["falseRejection"])
        self.assertEqual(1, report["uncertain"]["count"])

    def test_repaired_candidate_does_not_improve_the_first_pass(self):
        report = calibrate([
            observed("a", Label.WRONG, Verdict.ACCEPTED),
            observed("a", Label.CORRECT, Verdict.ACCEPTED, attempt=2),
        ])["MODEL_ASSESSMENT"]
        self.assertEqual(1.0, report["falseAcceptance"]["rate"])
        self.assertEqual(1, report["repairedNotScored"])

    def test_missing_class_has_no_rate_instead_of_zero_errors(self):
        report = calibrate([observed("a", Label.CORRECT, Verdict.ACCEPTED)])["MODEL_ASSESSMENT"]
        self.assertIsNone(report["falseAcceptance"]["rate"])

    def test_evaluators_are_never_mixed(self):
        report = calibrate([
            observed("a", Label.WRONG, Verdict.ACCEPTED),
            observed("a", Label.WRONG, Verdict.REJECTED, evaluator=Evaluator.STRUCTURAL_VERIFIER.value),
        ])
        self.assertEqual(1, report["MODEL_ASSESSMENT"]["falseAcceptance"]["count"])
        self.assertEqual(0, report["STRUCTURAL_VERIFIER"]["falseAcceptance"]["count"])

    def test_label_from_a_model_and_duplicates_are_refused(self):
        with self.assertRaises(ValueError):
            calibrate([observed("a", Label.CORRECT, Verdict.ACCEPTED, labelSource="MODEL")])
        with self.assertRaises(ValueError):
            calibrate([observed("a", Label.CORRECT, Verdict.ACCEPTED)] * 2)


if __name__ == "__main__":
    unittest.main()
