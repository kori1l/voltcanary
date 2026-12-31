import unittest
from datetime import datetime, timedelta, timezone

from app.models.failure_evaluation import FailurePredictionEvaluator
from app.models.failure_prediction_model import FailurePredictionModel
from app.models.failure_target import FailureTargetSample


class FailureCorrectnessTest(unittest.TestCase):
    def test_failure_probability_band_boundaries_preserve_the_published_policy(self):
        for score, expected in [
            (0.0, "LOW"),
            (0.349999, "LOW"),
            (0.35, "MEDIUM"),
            (0.599999, "MEDIUM"),
            (0.6, "HIGH"),
            (0.799999, "HIGH"),
            (0.8, "CRITICAL"),
            (1.0, "CRITICAL"),
        ]:
            with self.subTest(score=score):
                self.assertEqual(FailurePredictionModel.risk_band(score), expected)

    def test_forest_importance_does_not_claim_a_signed_per_observation_effect(self):
        model = FailurePredictionModel("sklearn-random-forest-failure-v1")
        model.fit(self.samples())
        drivers = model.risk_drivers({"power": 20.0, "temperature": 2.0})
        self.assertTrue(drivers)
        self.assertTrue(all(driver["direction"] == "model_importance" for driver in drivers))

    def test_non_finite_model_probability_is_rejected_before_it_can_be_clamped(self):
        from types import SimpleNamespace

        for value in (float("nan"), float("inf"), float("-inf")):
            model = FailurePredictionModel()
            model.pipeline = SimpleNamespace(predict_proba=lambda _: [[0.0, value]])
            with self.subTest(value=value), self.assertRaisesRegex(ValueError, "must be finite"):
                model.predict({"power": 1.0})

    def samples(self):
        start = datetime(2026, 1, 1, tzinfo=timezone.utc)
        return [
            FailureTargetSample(
                str(i),
                "device",
                start + timedelta(days=i),
                7,
                {"power": value, "temperature": value / 10},
                int(value > 25),
                None,
                None,
                None,
            )
            for i, value in enumerate([10.0, 20.0, 30.0, 40.0])
        ]

    def test_explanations_reconstruct_the_actual_logit_and_preserve_negative_contributions(self):
        model = FailurePredictionModel()
        model.fit(self.samples())
        for features in ({"power": 20.0, "temperature": 2.0}, {"power": 20.0}):
            with self.subTest(features=features):
                drivers = model.risk_drivers({**features, "unknown": 1_000_000}, limit=100)
                expected = float(model.pipeline.decision_function([features])[0])
                reconstructed = sum(driver["contribution"] for driver in drivers)
                reconstructed += float(model.pipeline.named_steps["model"].intercept_[0])
                self.assertAlmostEqual(expected, reconstructed, places=5)
                self.assertTrue(all(driver["direction"] == "decreases_risk" for driver in drivers))
                self.assertNotIn("unknown", {driver["feature"] for driver in drivers})

    def test_one_observation_time_cannot_claim_independent_holdout(self):
        samples = self.samples()
        from dataclasses import replace

        samples = [replace(sample, prediction_at=samples[0].prediction_at) for sample in samples]
        self.assertIsNone(FailurePredictionEvaluator().time_based_split(samples))

    def test_training_labels_never_look_into_the_holdout_period(self):
        from dataclasses import replace

        base = self.samples()[0]
        spaced = [
            replace(
                base,
                sample_id=str(i),
                prediction_at=base.prediction_at + timedelta(days=i),
                target=i % 2,
            )
            for i in range(40)
        ]
        evaluator = FailurePredictionEvaluator()
        split = evaluator.time_based_split(spaced)
        cutoff = min(sample.prediction_at for sample in split.validation_samples)
        self.assertEqual(
            max(sample.prediction_at for sample in split.train_samples) + timedelta(days=7), cutoff
        )
        provided = [
            replace(sample, split_assignment="TRAIN" if i < 28 else "VALIDATION")
            for i, sample in enumerate(spaced)
        ]
        self.assertEqual(len(evaluator.time_based_split(provided).train_samples), 22)

    def test_partitions_by_device_keep_overlapping_training_samples(self):
        from dataclasses import replace

        samples = [
            replace(sample, target=i % 2, device_id=str(i % 2), split_assignment="TRAIN")
            for i, sample in enumerate(self.samples())
        ]
        held_out = [replace(sample, split_assignment="VALIDATION") for sample in samples]
        split = FailurePredictionEvaluator().time_based_split(samples + held_out)
        self.assertEqual(len(split.train_samples), len(samples))

    def test_artifact_gate_follows_the_load_result_only_when_required(self):
        from types import SimpleNamespace

        from app.schemas.training import ApprovalGateProfile
        from app.services.approval_gates import ApprovalGateEvaluator

        for required, loadable, expected in [
            (True, True, True),
            (True, False, False),
            (False, True, True),
            (False, False, True),
        ]:
            request = SimpleNamespace(
                approval_gate_profile=ApprovalGateProfile(requireArtifactLoadTest=required),
                minimum_positive_labels=None,
                minimum_label_coverage=None,
            )
            gates = ApprovalGateEvaluator().approval_metadata(request, {}, "hash", {}, loadable)
            gate = next(g for g in gates["criteria"] if g["name"] == "artifact_load_test")
            with self.subTest(required=required, loadable=loadable):
                self.assertEqual(gate["passed"], expected)
                self.assertEqual(gate["observed"], float(loadable))

    def test_serialization_check_detects_an_unreadable_model(self):
        model = FailurePredictionModel()
        model.fit(self.samples())
        self.assertTrue(model.survives_serialization({"power": 20.0}))
        model.serialized_pipeline = lambda: b"not a model"
        self.assertFalse(model.survives_serialization({"power": 20.0}))

    def test_duplicate_observation_times_stay_on_one_side_of_holdout(self):
        from dataclasses import replace

        samples = self.samples()
        # Both classes before the boundary; multiple devices at each timestamp.
        samples = [
            replace(sample, target=i % 2, horizon_days=1) for i, sample in enumerate(samples)
        ]
        samples += [
            replace(sample, sample_id="copy-" + sample.sample_id, device_id="other")
            for sample in samples
        ]
        split = FailurePredictionEvaluator().time_based_split(list(reversed(samples)))
        self.assertIsNotNone(split)
        self.assertLess(
            max(sample.prediction_at for sample in split.train_samples),
            min(sample.prediction_at for sample in split.validation_samples),
        )
