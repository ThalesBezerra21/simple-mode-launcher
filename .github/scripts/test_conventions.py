#!/usr/bin/env python3
"""Tests of the check that asks a PR for app tests (`conventions.py tests`)."""

import unittest
from pathlib import Path

from conventions import check_body, missing_tests

CODE = "app/src/main/java/com/modosimples/launcher/Focus.kt"
TEST = "app/src/test/java/com/modosimples/launcher/rules/FocusSessionTest.kt"


class MissingTestsTest(unittest.TestCase):
    def fails(self, title, changed, added=None, body=""):
        return missing_tests(title, body, changed, changed if added is None else added) is not None

    def test_feat_and_fix_need_tests(self):
        for title in ("feat: x", "fix(pin): x", "feat(focus)!: x"):
            self.assertTrue(self.fails(title, [CODE]), title)
            self.assertFalse(self.fails(title, [CODE, TEST]), title)

    def test_deleting_a_test_is_not_adding_one(self):
        self.assertTrue(self.fails("fix: x", [CODE, TEST], added=[CODE]))

    def test_other_types_do_not(self):
        for title in ("refactor: x", "docs: x", "perf(home): x", "chore(release): 1.0.0"):
            self.assertFalse(self.fails(title, [CODE]), title)

    def test_changes_outside_the_app_code_do_not(self):
        self.assertFalse(self.fails("fix: x", ["app/src/main/res/values/strings.xml", ".github/workflows/ci.yml"]))

    def test_reason_must_be_given(self):
        self.assertFalse(self.fails("fix: x", [CODE], body="Text.\n\nNo tests: only on a real phone\n"))
        for body in ("No tests:", "No tests: n/a", "No tests:\n\nThe rest of the text", "<!-- No tests: only on a phone -->"):
            self.assertTrue(self.fails("fix: x", [CODE], body=body), body)

    def test_the_empty_template_gives_no_reason(self):
        template = (Path(__file__).parent.parent / "pull_request_template.md").read_text(encoding="utf-8")
        self.assertTrue(self.fails("fix: x", [CODE], body=template))
        self.assertEqual([], check_body(template, "PR description"))


if __name__ == "__main__":
    unittest.main()
