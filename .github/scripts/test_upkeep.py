#!/usr/bin/env python3
"""Tests of the helper of the "Code upkeep" workflow (`upkeep.py`)."""

import unittest

from upkeep import AUTHOR, LABEL, issue_body, own_issues, previous, save_issue, unused_names

FINDING = {"kind": "repeated", "title": "PIN request", "places": ["app/A.kt:3-9", "app/B.kt:4"],
           "why": "Calls a @BackgroundThread\nfunction", "suggestion": "Share it"}


def issue(number, state="open", reason=None, body="", author=AUTHOR):
    return {"number": number, "state": state, "state_reason": reason, "body": body,
            "user": {"login": author}, "html_url": f"https://example.com/{number}"}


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


class IssueTest(unittest.TestCase):
    def save(self, findings, issues, labels=(LABEL,)):
        calls = []

        def call(path, *args, data=None):
            if path.startswith("labels?"):
                return [{"name": name} for name in labels]
            calls.append((path, args, data))
            return issue(9)
        save_issue(findings, issues, "body", call)
        return calls

    def test_opens_one_issue_and_then_updates_it(self):
        (path, _, data), = self.save([FINDING], [issue(1, "closed", "completed")])
        self.assertEqual(("issues", [LABEL]), (path, data["labels"]))
        self.assertEqual([("issues/2", ("-X", "PATCH"), {"body": "body"})], self.save([FINDING], [issue(2)]))

    def test_creates_the_label_the_first_time(self):
        calls = self.save([FINDING], [], labels=["bug"])
        self.assertEqual(["labels", "issues"], [path for path, _, _ in calls])

    def test_nothing_found(self):
        self.assertEqual([], self.save([], []))
        self.assertEqual("issues/2", self.save([], [issue(2)])[0][0])
        self.assertIn("can be closed", issue_body([], "o/r", "abc"))

    def test_body_links_the_code_and_mentions_nobody(self):
        body = issue_body([FINDING], "o/r", "abc")
        self.assertIn("(https://github.com/o/r/blob/abc/app/A.kt#L3-L9)", body)
        self.assertIn("(https://github.com/o/r/blob/abc/app/B.kt#L4)", body)
        self.assertNotIn("@BackgroundThread", body)
        self.assertNotIn("## Unused code", body)

    def test_previous_tells_open_from_dismissed(self):
        text = previous([issue(1, body="now"), issue(2, "closed", "not_planned", "no"), issue(3, "closed", "completed", "done")])
        opened, dismissed = text.split("# Dismissed")
        self.assertIn("now", opened)
        self.assertIn("no", dismissed)
        self.assertNotIn("done", text)

    def test_issues_of_other_people_are_ignored(self):
        self.assertEqual([1], [i["number"] for i in own_issues([issue(1), issue(2, author="someone")])])


if __name__ == "__main__":
    unittest.main()
