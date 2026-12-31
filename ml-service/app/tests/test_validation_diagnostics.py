from uuid import uuid4

from app.tests.ml_fixtures import MlTestCase
from app.validation_diagnostics import correlation_id, validation_failures


class ValidationDiagnosticsTest(MlTestCase):
    def test_structural_diagnostics_drop_input_message_context_and_unknown_keys(self):
        errors = [
            {
                "loc": ("body", "rows", 0, "timestamp", "private-key-secret"),
                "type": "datetime_parsing",
                "input": "private-value-secret",
                "msg": "private-message-secret",
                "ctx": {"error": "private-context-secret"},
            }
        ] * 20
        diagnostics = validation_failures(errors)
        self.assertEqual(len(diagnostics), 10)
        self.assertEqual(
            diagnostics[0],
            {"loc": ["body", "rows", 0, "timestamp", "[field]"], "type": "datetime_parsing"},
        )
        self.assertNotIn("secret", str(diagnostics))

    def test_uuid_correlation_is_bounded_and_invalid_values_are_not_echoed(self):
        valid = str(uuid4())
        self.assertEqual(correlation_id(valid), valid)
        self.assertEqual(correlation_id("private-secret\nforged-log"), "invalid")

    def test_rejected_request_logs_field_type_and_cross_service_correlation(self):
        correlation = str(uuid4())
        with self.assertLogs("voltcanary.ml.requests", level="WARNING") as logs:
            response = self.client.post(
                "/inference",
                json={"deviceId": "test", "timestamp": "private-secret"},
                headers={"X-Correlation-Id": correlation},
            )
        self.assertEqual(response.status_code, 400)
        text = " ".join(logs.output)
        self.assertIn("timestamp", text)
        self.assertIn("datetime_from_date_parsing", text)
        self.assertIn(correlation, text)
        self.assertNotIn("private-secret", text)
