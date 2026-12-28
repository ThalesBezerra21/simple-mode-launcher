#!/usr/bin/env python3
"""Tests of the checks on the PR template (`conventions.py sections`) and on its app tests (`tests`)."""

import unittest
from pathlib import Path

from conventions import check_body, missing_sections, missing_tests

CODE = "app/src/main/java/com/modosimples/launcher/Focus.kt"
TEMPLATE = (Path(__file__).parent.parent / "pull_request_template.md").read_text(encoding="utf-8")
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
        self.assertTrue(self.fails("fix: x", [CODE], body=TEMPLATE))
        self.assertEqual([], check_body(TEMPLATE, "PR description"))


class MissingSectionsTest(unittest.TestCase):
    GOOD = "## What changes\n\nX.\n\n## Tests\n\nNone: only docs.\n\n## On a real phone\n\nNothing\n"

    def problems(self, body):
        return len(missing_sections(body, TEMPLATE))

    def test_filled_in(self):
        self.assertEqual(0, self.problems(self.GOOD))
        self.assertEqual(0, self.problems(self.GOOD.replace("\n", "\r\n")))  # as GitHub sends it
        self.assertEqual(0, self.problems("Intro.\n\n" + self.GOOD + "\n## Another one\n"))

    def test_untouched_template_and_empty_description(self):
        self.assertEqual(3, self.problems(TEMPLATE))
        self.assertEqual(3, self.problems(""))

    def test_each_section_is_needed(self):
        self.assertEqual(1, self.problems(self.GOOD.replace("## Tests", "")))

    def test_check_box_or_comment_is_not_an_answer(self):
        for text in ("- [x] I broke each new rule on purpose", "<!-- None: only docs. -->", ""):
            self.assertEqual(1, self.problems(self.GOOD.replace("None: only docs.", text)), text)


if __name__ == "__main__":
    unittest.main()
