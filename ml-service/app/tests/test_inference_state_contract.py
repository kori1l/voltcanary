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
                "modelType": "baseline",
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

    def test_invalid_prediction_or_risk_state_is_rejected(self):
        for change in ({"predictionStatus": "TRAINED_MODLE"}, {"riskLevel": "URGENT"}):
            with self.subTest(change=change), self.assertRaises(ValidationError):
                self.response(**change)
