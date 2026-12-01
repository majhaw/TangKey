#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
import unittest
from check_requirements_traceability import check, START, END

class TraceabilityTests(unittest.TestCase):
    def test_exact_active_ids_ignore_historical(self):
        srs = "| FR-101 | a |\n| SR-101 | b |"
        self.assertEqual(2, check(srs, START + srs + "\n" + END + srs))
        for bad in ("| FR-101 | a |", srs + "\n| FR-101 | x |", srs + "\n| SR-999 | x |"):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                check(srs, START + bad + "\n" + END)

    def test_missing_boundaries_and_normative_duplicates(self):
        row = "| FR-101 | a |\n"
        for matrix in (row, START + row, START + START + row + END):
            with self.subTest(matrix=matrix), self.assertRaises(ValueError):
                check(row, matrix)
        with self.assertRaises(ValueError):
            check(row + row, START + row + END)

if __name__ == "__main__":
    unittest.main()
