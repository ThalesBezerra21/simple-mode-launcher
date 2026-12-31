#!/usr/bin/env python3
"""Helper of the "Code upkeep" workflow (see CONTRIBUTING.md). Only the standard library.

  upkeep.py unused     public names that the app only mentions where they're declared
  upkeep.py previous   earlier issues of the review: the open one and the ones closed as not planned
  upkeep.py issue      opens or updates the issue with the findings in $FINDINGS (JSON)

"previous" and "issue" use the gh command, with $GH_TOKEN and $GITHUB_REPOSITORY.
"""

import collections
import json
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
LABEL = "code-upkeep"
TITLE = "Code upkeep: repeated or unused code"
AUTHOR = "github-actions[bot]"
HEADINGS = {"repeated": "Repeated code", "unused": "Unused code"}

DECLARATION = re.compile(
    r"\b(?:fun|val|var|class|object|interface)\s+(?:<[^>]*>\s*)?(?:[\w<>?]+\.)*(\w+)")
NOT_PUBLIC = re.compile(r"\b(?:private|override)\b")


# ---------- Unused names ----------

def without_comment_lines(text):
    return "\n".join("" if line.lstrip().startswith(("//", "/*", "*")) else line for line in text.splitlines())


def unused_names(kotlin, xml, tests):
    """[(path, line, name, used by tests)]. [kotlin], [xml] and [tests] are {path: text}."""
    code = {path: without_comment_lines(text) for path, text in kotlin.items()}
    count = collections.Counter()
    for text in [*code.values(), *xml.values()]:
        count.update(re.findall(r"\w+", text))
    in_tests = set(re.findall(r"\w+", "\n".join(map(without_comment_lines, tests.values()))))
    found = []
    for path, text in sorted(code.items()):
        for number, line in enumerate(text.splitlines(), 1):
            if NOT_PUBLIC.search(line):
                continue
            for name in DECLARATION.findall(line):
                if count[name] == 1:
                    found.append((path, number, name, name in in_tests))
    return found


def read(folder, pattern):
    return {str(p.relative_to(ROOT)): p.read_text(encoding="utf-8") for p in sorted((ROOT / folder).rglob(pattern))}


# ---------- Issue ----------

def gh(path, *args, data=None):
    command = ["gh", "api", f"repos/{os.environ['GITHUB_REPOSITORY']}/{path}", *args]
    if data is not None:
        command += ["--input", "-"]
    result = subprocess.run(command, input=None if data is None else json.dumps(data),
                            capture_output=True, text=True, encoding="utf-8")
    if result.returncode:
        raise SystemExit(f"gh api {path} failed: {result.stderr.strip()}")
    return json.loads(result.stdout) if result.stdout.strip() else None


def own_issues(issues):
    """Only the issues this workflow opened: anyone can open an issue, with any text."""
    return [i for i in issues if "pull_request" not in i and i["user"]["login"] == AUTHOR]


def fetch_issues():
    return own_issues(gh(f"issues?labels={LABEL}&state=all&per_page=100"))


def open_issue(issues):
    return next((i for i in issues if i["state"] == "open"), None)


def previous(issues):
    current = open_issue(issues)
    dismissed = [i for i in issues if i["state"] == "closed" and i.get("state_reason") == "not_planned"]
    parts = ["# Open", (current["body"] or "") if current else "None.", "# Dismissed"]
    parts += [i["body"] or "" for i in dismissed] or ["None."]
    return "\n\n".join(parts)


def safe(text):
    """Text of a finding in one line, that notifies nobody (`@BackgroundThread` is also a user name)."""
    return re.sub(r"\s+", " ", text).strip().replace("@", "@\u200b").replace("<", "&lt;")


def issue_body(findings, repository, commit):
    if not findings:
        return "The last review found nothing left to fix here. This issue can be closed.\n"
    out = ["Found by the weekly [code upkeep]"
           f"(https://github.com/{repository}/blob/develop/CONTRIBUTING.md#code-upkeep) review, at {commit}. "
           "It's written by an AI: check it before changing code."]
    for kind, heading in HEADINGS.items():
        chosen = [f for f in findings if f["kind"] == kind]
        if chosen:
            out.append(f"## {heading}")
        for f in chosen:
            places = "\n".join(f"- {place(p, repository, commit)}" for p in f["places"])
            out.append(f"### {safe(f['title'])}\n\n{places}\n\n{safe(f['why'])}\n\n**Suggestion:** {safe(f['suggestion'])}")
    out.append("---\nClose it as **not planned** to never hear about any of these again, or as completed when "
               "they're fixed. To dismiss only one, add it to the accepted list in `.github/prompts/code-upkeep.md`.")
    return "\n\n".join(out) + "\n"


def place(text, repository, commit):
    """Link to a `path:line` (or `path:first-last`) of the repository, or its text."""
    m = re.fullmatch(r"([\w./-]+):(\d+)(?:-(\d+))?", text.strip())
    if not m:
        return safe(text)
    lines = f"#L{m[2]}" + (f"-L{m[3]}" if m[3] else "")
    return f"[`{m[0]}`](https://github.com/{repository}/blob/{commit}/{m[1]}{lines})"


def save_issue(findings, issues, body, call=gh):
    """Keeps a single issue open. Returns what was done."""
    current = open_issue(issues)
    if current:
        call(f"issues/{current['number']}", "-X", "PATCH", data={"body": body})
        return f"Updated {current['html_url']} ({len(findings)} findings)."
    if not findings:
        return "Nothing worth an issue."
    if not any(label["name"] == LABEL for label in call("labels?per_page=100")):
        call("labels", data={"name": LABEL, "color": "c5def5", "description": "Weekly review of repeated and unused code"})
    created = call("issues", data={"title": TITLE, "body": body, "labels": [LABEL]})
    return f"Opened {created['html_url']} ({len(findings)} findings)."


def main(command):
    if command == "unused":
        names = unused_names(read("app/src/main/java", "*.kt"),
                             {**read("app/src/main/res", "*.xml"), **read("app/src/main", "AndroidManifest.xml")},
                             read("app/src/test", "*.kt"))
        for path, line, name, tested in names:
            print(f"{path}:{line} {name}" + (" (tests only)" if tested else ""))
    elif command == "previous":
        print(previous(fetch_issues()))
    elif command == "issue":
        findings = json.loads(os.environ["FINDINGS"])["findings"]
        commit = subprocess.run(["git", "rev-parse", "HEAD"], cwd=ROOT, check=True, capture_output=True, text=True).stdout.strip()
        print(save_issue(findings, fetch_issues(), issue_body(findings, os.environ["GITHUB_REPOSITORY"], commit)))
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) == 2 else "")
