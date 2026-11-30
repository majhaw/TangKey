# SPDX-License-Identifier: GPL-3.0-only
import unittest
from scan_runtime_advisories import scan


def inventory():
    return {"format": "tangkey-runtime-inventory-v2",
            "components": [
                {"kind": "project", "ref": "project::android-app"},
                {"kind": "maven", "ref": "maven:g:a:1", "group": "g", "name": "a", "version": "1"},
                {"kind": "maven", "ref": "maven:g:b:2", "group": "g", "name": "b", "version": "2"}]}


class AdvisoryScanTest(unittest.TestCase):
    def test_no_matches_and_public_coordinates_only(self):
        def request(path, payload=None):
            self.assertEqual(path, "querybatch")
            self.assertEqual(payload, {"queries": [
                {"package": {"ecosystem": "Maven", "name": "g:a"}, "version": "1"},
                {"package": {"ecosystem": "Maven", "name": "g:b"}, "version": "2"}]})
            return {"results": [{}, {}]}
        result = scan(inventory(), request)
        self.assertEqual(result["status"], "no-matches-reported")
        self.assertEqual(len(result["components"]), 2)

    def test_partial_pagination_and_advisory_detail(self):
        def request(path, payload=None):
            if path == "vulns/GHSA-test":
                return {"id": "GHSA-test", "modified": "2026-11-30", "summary": "fixture"}
            if len(payload["queries"]) == 2:
                return {"results": [{"next_page_token": "more"}, {}]}
            self.assertEqual(payload["queries"][0]["page_token"], "more")
            self.assertEqual(payload["queries"][0]["package"]["name"], "g:a")
            return {"results": [{"vulns": [{"id": "GHSA-test", "modified": "2026-11-30"}]}]}
        result = scan(inventory(), request)
        self.assertEqual(result["status"], "review-required")
        self.assertEqual(result["components"][0]["advisories"], ["GHSA-test"])
        self.assertEqual(result["components"][1]["advisories"], [])

    def test_missing_or_error_batch_is_not_clean(self):
        for result in ({"results": [{}]}, {"results": [{"error": "failure"}, {}]}, {}):
            with self.assertRaises(ValueError):
                scan(inventory(), lambda *_: result)

    def test_repeated_token_is_not_clean(self):
        def request(path, payload=None):
            return {"results": [{"next_page_token": "same"} for _ in payload["queries"]]}
        with self.assertRaises(ValueError):
            scan(inventory(), request)

    def test_changed_detail_is_not_clean(self):
        def request(path, payload=None):
            if path.startswith("vulns/"):
                return {"id": "GHSA-test", "modified": "changed"}
            return {"results": [{"vulns": [{"id": "GHSA-test", "modified": "original"}]}, {}]}
        with self.assertRaises(ValueError):
            scan(inventory(), request)

    def test_unknown_kind_or_duplicate_coordinate_is_rejected(self):
        for corrupt in ({"kind": "unknown"}, inventory()["components"][1]):
            data = inventory()
            data["components"].append(corrupt)
            with self.assertRaises(ValueError):
                scan(data, lambda *_: self.fail("Unexpected network request"))


if __name__ == "__main__":
    unittest.main()
