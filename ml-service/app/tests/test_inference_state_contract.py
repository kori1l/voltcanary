import unittest

from pydantic import ValidationError

from app.schemas.inference import InferenceResponse


class InferenceStateContractTest(unittest.TestCase):
    def response(self, **changes):
        return InferenceResponse.model_validate(
            {
                "deviceId": "device-1",
                "modelName": "model",
                "modelVersion": "1",
                "modelType": "baseline_heuristic",
                "modelStatus": "ACTIVE",
                "predictionStatus": "TRAINED_MODEL",
                "anomalyScore": 0.0,
                "degradationScore": 0.0,
                "riskLevel": "LOW",
                "confidence": 0.5,
                "signals": [],
                "explanations": [],
                "recommendedActions": [],
                "inputHash": "hash",
                **changes,
            }
        )

    def test_serialization_preserves_public_string_values(self):
        payload = self.response().model_dump(mode="json", by_alias=True)
        self.assertEqual(payload["predictionStatus"], "TRAINED_MODEL")
        self.assertEqual(payload["riskLevel"], "LOW")
        self.assertEqual(payload["modelType"], "baseline_heuristic")

    def test_invalid_prediction_or_risk_state_is_rejected(self):
        for change in (
            {"predictionStatus": "TRAINED_MODLE"},
            {"riskLevel": "URGENT"},
            {"modelType": "baseline"},
        ):
            with self.subTest(change=change), self.assertRaises(ValidationError):
                self.response(**change)

    def test_driver_direction_and_failure_band_are_closed_wire_values(self):
        driver = {
            "feature": "power",
            "value": 12.0,
            "weight": -0.5,
            "contribution": -0.0,
            "direction": "decreases_risk",
        }
        payload = self.response(failureRiskBand="MEDIUM", riskDrivers=[driver]).model_dump(
            mode="json", by_alias=True
        )
        self.assertEqual(payload["riskDrivers"], [driver])
        self.assertEqual(payload["failureRiskBand"], "MEDIUM")
        for change in [
            {"failureRiskBand": "URGENT"},
            {"failureRiskBand": 1},
            {"riskDrivers": [{**driver, "direction": "decrease"}]},
            {"riskDrivers": [{**driver, "contribution": float("nan")}]},
            {"riskDrivers": [{**driver, "feature": " "}]},
            {"riskDrivers": [{"feature": "power", "direction": "model_importance"}]},
        ]:
            with self.subTest(change=change), self.assertRaises(ValidationError):
                self.response(**change)
