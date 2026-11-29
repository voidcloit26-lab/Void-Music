import json
import os
import unittest
from unittest.mock import patch

from guardian.stage_readiness import create_app


class StageReadinessEntryTests(unittest.TestCase):
    def test_default_and_invalid_mode_fail_closed(self):
        for env in ({}, {"VOID_V2_STAGE_READINESS_ONLY": "invalid"}):
            with patch.dict(os.environ, env, clear=True):
                with self.assertRaises(RuntimeError):
                    create_app()

    def test_explicit_account_mode_delegates(self):
        marker = object()
        with patch.dict(os.environ, {"VOID_V2_STAGE_READINESS_ONLY": "false"}, clear=True):
            with patch("guardian.stage_app.create_app", return_value=marker) as factory:
                self.assertIs(create_app(), marker)
                factory.assert_called_once_with()

    def test_unconfigured_readiness_does_not_expose_account_routes(self):
        with patch.dict(os.environ, {"VOID_V2_STAGE_READINESS_ONLY": "true"}, clear=True):
            app = create_app()
        def request(path, method="GET"):
            statuses = []
            body = b"".join(app({"PATH_INFO": path, "REQUEST_METHOD": method}, lambda status, headers: statuses.append(status)))
            return statuses[0], json.loads(body)
        status, body = request("/healthz")
        self.assertEqual(status, "200 OK")
        self.assertEqual(body["status"], "configuration_required")
        self.assertFalse(body["account_routes_enabled"])
        self.assertEqual(request("/v2/challenge", "POST")[0], "404 Not Found")
        self.assertEqual(request("/healthz", "POST")[0], "405 Method Not Allowed")
