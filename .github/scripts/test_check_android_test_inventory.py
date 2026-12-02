#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from check_android_test_inventory import check, PREFIX, SOURCE


class InventoryTests(unittest.TestCase):
    def setUp(self):
        self.temp = TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.runner = self.root / 'tang-core/native/test-android.sh'
        self.runner.parent.mkdir(parents=True)
        self.source = self.root / SOURCE
        self.source.mkdir(parents=True)
        (self.source / 'One.kt').write_text('@Test fun one() {}\n@Test fun two() {}\n')
        (self.source / 'Two.kt').write_text('@Test fun one() {}\n')
        self.selection()

    def selection(self, expected=3, first=None):
        first = first or PREFIX + 'One,' + PREFIX + 'Two'
        self.runner.write_text(f"  classes='{first}'\n  expected={expected}\nelse\n  classes='{PREFIX}One'\n  expected=2\nfi\n")

    def test_exact_counts(self):
        self.assertEqual(check(self.root), [(29, 2, 3), (36, 1, 2)])

    def test_stale_count(self):
        self.selection(expected=2)
        with self.assertRaisesRegex(ValueError, 'source declares 3'):
            check(self.root)

    def test_duplicate_class(self):
        self.selection(first=PREFIX + 'One,' + PREFIX + 'One')
        with self.assertRaisesRegex(ValueError, 'duplicate class'):
            check(self.root)

    def test_conditional_test(self):
        (self.source / 'One.kt').write_text('@Ignore\n@Test fun one() {}\n')
        with self.assertRaisesRegex(ValueError, 'conditional/custom'):
            check(self.root)

    def test_missing_source(self):
        (self.source / 'One.kt').unlink()
        with self.assertRaises(FileNotFoundError):
            check(self.root)

    def test_ambiguous_annotation(self):
        (self.source / 'One.kt').write_text('@Test(expected = Exception::class) fun one() {}\n')
        with self.assertRaisesRegex(ValueError, 'ambiguous'):
            check(self.root)


if __name__ == '__main__':
    unittest.main()
