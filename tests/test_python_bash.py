import importlib.util
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
from urllib.parse import parse_qs, urlsplit

import requests

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("cep_example", ROOT / "api/v3/api.py")
example = importlib.util.module_from_spec(spec)
spec.loader.exec_module(example)


class PythonClientTest(unittest.TestCase):
    def setUp(self):
        self.session = requests.Session()
        self.addCleanup(self.session.close)
        self.api = example.CepAberto("test-token", self.session)
        self.body = '{"cep":"01001000"}'
        self.status = 200
        self.calls = []

        def respond(request, **kwargs):
            self.calls.append((request, kwargs))
            response = requests.Response()
            response.status_code = self.status
            response._content = self.body.encode("utf-8")
            response.encoding = "utf-8"
            response.headers["Retry-After"] = "86400"
            response.request = request
            response.url = request.url
            return response

        self.send = patch.object(self.session, "send", side_effect=respond)
        self.send.start()
        self.addCleanup(self.send.stop)

    def test_all_endpoints_send_one_authenticated_request_with_timeout(self):
        cases = [
            (lambda: self.api.search_by_cep("01001000"), "GET", "cep", {"cep": ["01001000"]}),
            (lambda: self.api.search_nearest(-23.5, -46.6), "GET", "nearest", {"lat": ["-23.5"], "lng": ["-46.6"]}),
            (lambda: self.api.search_by_address("SP", "São Paulo", "Praça & Rua", "Sé"), "GET", "address",
             {"estado": ["SP"], "cidade": ["São Paulo"], "logradouro": ["Praça & Rua"], "bairro": ["Sé"]}),
            (lambda: self.api.search_cities("AM"), "GET", "cities", {"estado": ["AM"]}),
            (lambda: self.api.update_ceps(["01001000", "41400120"]), "POST", "update", {"ceps": ["01001000,41400120"]}),
        ]
        for call, method, endpoint, parameters in cases:
            with self.subTest(endpoint=endpoint):
                self.calls.clear()
                call()
                self.assertEqual(1, len(self.calls))
                request, kwargs = self.calls[0]
                self.assertEqual(method, request.method)
                self.assertEqual("/api/v3/" + endpoint, urlsplit(request.url).path)
                self.assertEqual("Token token=test-token", request.headers["Authorization"])
                self.assertEqual((5, 60), kwargs["timeout"])
                self.assertEqual(parameters, parse_qs(request.body if method == "POST" else urlsplit(request.url).query))

    def test_empty_results_and_leading_zeros_are_preserved(self):
        self.assertEqual("01001000", self.api.search_by_cep("01001000")["cep"])
        self.body = "{}"
        self.assertEqual({}, self.api.search_by_cep("99999999"))
        self.body = '[]'
        self.assertEqual([], self.api.search_cities("ZZ"))
        self.body = '["01001000"]'
        self.assertEqual(["01001000"], self.api.update_ceps(["01001000"]))

    def test_errors_are_checked_before_json_decoding_and_keep_retry_after(self):
        for status, body in [(400, '{"message":"invalid"}'), (401, "Unauthorized"),
                             (403, "Rate Limit Exceeded"), (429, '{"message":"quota"}')]:
            with self.subTest(status=status):
                self.status, self.body = status, body
                with self.assertRaises(requests.HTTPError) as caught:
                    self.api.search_by_cep("01001000")
                self.assertEqual(status, caught.exception.response.status_code)
                self.assertEqual("86400", caught.exception.response.headers["Retry-After"])

    def test_network_timeout_and_malformed_success_are_not_successes(self):
        with patch.object(self.session, "send", side_effect=requests.Timeout("timeout")):
            with self.assertRaises(requests.Timeout):
                self.api.update_ceps(["01001000"])
        self.body = "<html>bad gateway</html>"
        with self.assertRaises(requests.exceptions.JSONDecodeError):
            self.api.search_by_cep("01001000")

    def test_bairro_requires_logradouro_and_token_is_required(self):
        with self.assertRaises(ValueError):
            self.api.search_by_address("SP", "São Paulo", bairro="Sé")
        self.assertEqual([], self.calls)
        with patch.dict(os.environ, {}, clear=True), self.assertRaises(ValueError):
            example.CepAberto()


class BashClientTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        directory = Path(self.directory.name)
        self.capture = directory / "args.json"
        curl = directory / "curl"
        curl.write_text("#!/usr/bin/env python3\nimport json,os,sys\n"
                        "with open(os.environ['CAPTURE'], 'w') as f: json.dump(sys.argv[1:], f)\n"
                        "print('{}')\nsys.exit(int(os.environ.get('CURL_EXIT', '0')))\n")
        curl.chmod(0o755)
        self.env = {**os.environ, "PATH": str(directory) + os.pathsep + os.environ["PATH"],
                    "CAPTURE": str(self.capture), "CEPABERTO_TOKEN": "test-token"}

    def run_example(self, *args):
        return subprocess.run(["bash", str(ROOT / "api/v3/api.sh"), *args],
                              env=self.env, capture_output=True, text=True)

    def test_all_endpoints_use_encoded_parameters_and_correct_authentication(self):
        for args, params in [(("cep", "01001000"), ["cep=01001000"]),
                             (("nearest", "-23.5", "-46.6"), ["lat=-23.5", "lng=-46.6"]),
                             (("address", "SP", "São Paulo", "Praça & Rua"),
                              ["estado=SP", "cidade=São Paulo", "logradouro=Praça & Rua"]),
                             (("cities", "AM"), ["estado=AM"]),
                             (("update", "01001000,41400120"), ["ceps=01001000,41400120"])]:
            with self.subTest(operation=args[0]):
                result = self.run_example(*args)
                self.assertEqual(0, result.returncode, result.stderr)
                command = json.loads(self.capture.read_text())
                self.assertEqual("https://www.cepaberto.com/api/v3/" + args[0], command[-1])
                self.assertIn("Authorization: Token token=test-token", command)
                self.assertIn("--fail-with-body", command)
                self.assertIn("--max-time", command)
                for param in params:
                    self.assertEqual("--data-urlencode", command[command.index(param) - 1])
                self.assertEqual(args[0] != "update", "--get" in command)

    def test_http_failure_exit_status_is_preserved(self):
        self.env["CURL_EXIT"] = "22"
        self.assertEqual(22, self.run_example("cep", "01001000").returncode)

    def test_missing_token_and_invalid_arguments_send_no_request(self):
        self.env.pop("CEPABERTO_TOKEN")
        self.assertNotEqual(0, self.run_example("cep", "01001000").returncode)
        self.env["CEPABERTO_TOKEN"] = "test-token"
        self.assertNotEqual(0, self.run_example("nearest", "-23.5").returncode)
        self.assertFalse(self.capture.exists())


if __name__ == "__main__":
    unittest.main()
