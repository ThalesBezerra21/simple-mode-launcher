#!/usr/bin/env python3
"""Tests of the helper of the "Code upkeep" workflow (`upkeep.py`)."""

import unittest
from pathlib import Path

from conventions import check_body, missing_sections
from upkeep import AUTHOR, dismissed, open_pr, own_prs, pr_text, unused_names

TEMPLATE = (Path(__file__).parent.parent / "pull_request_template.md").read_text(encoding="utf-8")
ANSWER = {"found": True, "summary": "Shared it.", "title": "refactor(pin): share the request",
          "problem": "Two copies of the\n\n## PIN request.", "solution": "One function, marked @BackgroundThread.",
          "tests": "PinTest covers both screens.", "phone": "Nothing"}


def pr(number, state="open", merged=None, body="", author=AUTHOR):
    return {"number": number, "title": f"title {number}", "state": state, "body": body, "user": {"login": author},
            "pull_request": {"merged_at": merged}, "html_url": f"https://example.com/{number}"}


class UnusedNamesTest(unittest.TestCase):
    def names(self, kotlin, xml="", tests=""):
        return [(name, tested) for _, _, name, tested in unused_names({"A.kt": kotlin}, {"a.xml": xml}, {"T.kt": tests})]

    def test_only_names_that_nothing_mentions(self):
        self.assertEqual([("alone", False)], self.names("fun used() = 1\nfun alone() = used()"))
        self.assertEqual([("extra", False)], self.names("fun String.extra() = 1"))

    def test_xml_counts_as_use_and_tests_are_marked(self):
        self.assertEqual([], self.names("class Home", xml='<activity android:name=".Home"/>'))
        self.assertEqual([("Home", True)], self.names("class Home", tests="Home()"))

    def test_comments_are_not_use(self):
        self.assertEqual([("alone", False)], self.names("/** See [alone]. */\n// alone\nfun alone() = 1"))

    def test_private_and_override_are_left_out(self):
        self.assertEqual([], self.names("private fun a() = 1\noverride fun b() = 1"))


class EarlierPrsTest(unittest.TestCase):
    def test_open_pr(self):
        self.assertEqual("", open_pr([pr(1, "closed")]))
        self.assertEqual("https://example.com/2", open_pr([pr(1, "closed"), pr(2)]))

    def test_dismissed_is_closed_without_merging(self):
        text = dismissed([pr(1), pr(2, "closed"), pr(3, "closed", merged="2026-01-01")])
        self.assertIn("title 2", text)
        self.assertNotIn("title 1", text)
        self.assertNotIn("title 3", text)

    def test_other_findings_of_a_dismissed_pr_can_come_back(self):
        body = pr_text({**ANSWER, "others": ["another finding"]})[1]
        self.assertIn("another finding", body)
        text = dismissed([pr(1, "closed", body=body)])
        self.assertNotIn("another finding", text)
        self.assertIn("Two copies", text)
        self.assertIn("PinTest", text)

    def test_other_people_and_plain_issues_are_ignored(self):
        issue = {k: v for k, v in pr(3).items() if k != "pull_request"}
        self.assertEqual([1], [p["number"] for p in own_prs([pr(1), pr(2, author="someone"), issue])])


class TextTest(unittest.TestCase):
    def test_follows_the_conventions(self):
        for answer in (ANSWER, {**ANSWER, "others": ["another finding"]}):
            title, body = pr_text(answer)
            self.assertEqual(ANSWER["title"], title)
            self.assertEqual([], missing_sections(body, TEMPLATE))
            self.assertEqual([], check_body(body, "PR description"))

    def test_does_not_claim_what_nobody_did(self):
        body = pr_text(ANSWER)[1]
        self.assertIn("- [ ] I broke", body)
        self.assertIn("Not tried on one", body)

    def test_answer_cannot_add_sections_or_mention_people(self):
        body = pr_text(ANSWER)[1]
        self.assertNotIn("\n## PIN", body)
        self.assertNotIn("@BackgroundThread", body)

    def test_every_field_is_needed(self):
        with self.assertRaises(SystemExit):
            pr_text({**ANSWER, "tests": " "})


if __name__ == "__main__":
    unittest.main()
