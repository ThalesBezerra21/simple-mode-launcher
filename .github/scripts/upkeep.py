#!/usr/bin/env python3
"""Helper of the "Code upkeep" workflow (see CONTRIBUTING.md). Only the standard library.

  upkeep.py unused      public names that the app only mentions where they're declared
  upkeep.py open        address of the PR of this review that is still open, if any
  upkeep.py dismissed   text of the PRs of this review that were closed without merging
  upkeep.py text        title and description of the PR, from Claude's answer in $ANSWER (JSON), to
                        upkeep/title.txt and upkeep/body.md; tells the workflow whether there's a PR

"open" and "dismissed" use the gh command, with $GH_TOKEN and $GITHUB_REPOSITORY.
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
AUTHOR = "github-actions[bot]"
OTHERS = "### Also noticed"
REQUIRED = ("title", "problem", "solution", "tests", "phone")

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


# ---------- Earlier PRs ----------

def fetch_prs():
    path = f"repos/{os.environ['GITHUB_REPOSITORY']}/issues?labels={LABEL}&state=all&per_page=100"
    result = subprocess.run(["gh", "api", path], capture_output=True, text=True, encoding="utf-8")
    if result.returncode:
        raise SystemExit(f"gh api {path} failed: {result.stderr.strip()}")
    return own_prs(json.loads(result.stdout))


def own_prs(issues):
    """Only the PRs that this workflow opened (GitHub lists PRs as issues): the text of others isn't trusted."""
    return [i for i in issues if "pull_request" in i and i["user"]["login"] == AUTHOR]


def open_pr(prs):
    return next((p["html_url"] for p in prs if p["state"] == "open"), "")


def dismissed(prs):
    """What was closed without merging. The other findings its text mentions weren't dismissed."""
    closed = [p for p in prs if p["state"] == "closed" and not p["pull_request"].get("merged_at")]
    texts = [f"# {p['title']}\n\n" + re.sub(rf"^{OTHERS}$.*?(?=^## |\Z)", "", p["body"] or "", flags=re.M | re.S)
             for p in closed]
    return "\n\n".join(texts) or "None."


# ---------- Text of the PR ----------

def safe(text):
    """One line that can't break the description nor notify anyone (`@BackgroundThread` is also a user name)."""
    return re.sub(r"\s+", " ", text).strip().replace("@", "@\u200b").replace("<", "&lt;")


def pr_text(answer):
    """(title, description) with the sections of .github/pull_request_template.md."""
    missing = [field for field in REQUIRED if not answer.get(field, "").strip()]
    if missing:
        raise SystemExit(f"Claude's answer has no {', '.join(missing)}.")
    text = {field: safe(answer[field]) for field in REQUIRED}
    others = "".join(f"- {safe(o)}\n" for o in answer.get("others", []))
    body = f"""\
Opened by the weekly [code upkeep](https://github.com/{os.environ.get('GITHUB_REPOSITORY', '')}/blob/develop/CONTRIBUTING.md#code-upkeep) review and written by an AI: check it before merging.

- To run the CI, tap **Ready for review**.
- If it isn't worth it, close it without merging: it won't be proposed again.

## What changes

{text['problem']}

{text['solution']}

{f"{OTHERS}{chr(10) * 2}{others}" if others else ""}
## Tests

{text['tests']}

The build with lint and all the tests passed in the workflow before this PR was opened. Nobody has broken the new rules on purpose yet.

- [ ] I broke each new rule on purpose, and its test failed

## On a real phone

Not tried on one. To try: {text['phone']}
"""
    return re.sub(r"\s+", " ", answer["title"]).strip(), re.sub(r"\n{3,}", "\n\n", body)


def write_text(answer):
    if answer["found"]:
        title, body = pr_text(answer)
        (ROOT / "upkeep/title.txt").write_text(title + "\n", encoding="utf-8")
        (ROOT / "upkeep/body.md").write_text(body, encoding="utf-8")
    for variable, line in (("GITHUB_OUTPUT", f"found={str(answer['found']).lower()}"),
                           ("GITHUB_STEP_SUMMARY", safe(answer["summary"]))):
        if variable in os.environ:
            with open(os.environ[variable], "a", encoding="utf-8") as file:
                file.write(line + "\n")
    print(answer["summary"])


def main(command):
    if command == "unused":
        names = unused_names(read("app/src/main/java", "*.kt"),
                             {**read("app/src/main/res", "*.xml"), **read("app/src/main", "AndroidManifest.xml")},
                             read("app/src/test", "*.kt"))
        for path, line, name, tested in names:
            print(f"{path}:{line} {name}" + (" (tests only)" if tested else ""))
    elif command == "open":
        print(open_pr(fetch_prs()))
    elif command == "dismissed":
        print(dismissed(fetch_prs()))
    elif command == "text":
        if not os.environ.get("ANSWER"):
            raise SystemExit("Claude gave no answer: see the log of its step.")
        write_text(json.loads(os.environ["ANSWER"]))
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) == 2 else "")
