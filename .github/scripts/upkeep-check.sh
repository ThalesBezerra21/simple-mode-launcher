#!/usr/bin/env bash
# Commits the change that Claude left in the working tree of the "Code upkeep" workflow and checks it
# like a PR: the conventions, the build with lint, and the tests. $BASE is the commit it starts from.
# The end of the output goes to upkeep/check.log, which Claude reads if something fails.
set -uo pipefail
cd "$(dirname "$0")/../.."

check() {
  # From the start again: the second time there's already a commit.
  git reset -q --soft "$BASE" && git add -A || return 1
  if git diff --cached --name-only --no-renames | grep -vE '^(app|lint-checks)/src/'; then
    echo "Only app/src and lint-checks/src can change."
    return 1
  fi
  if git diff --cached --quiet; then
    echo "found is true, but no file changed."
    return 1
  fi
  local PR_TITLE PR_BODY
  PR_TITLE=$(cat upkeep/title.txt)
  PR_BODY=$(cat upkeep/body.md)
  export PR_TITLE PR_BODY
  git -c user.name=upkeep -c user.email=upkeep@localhost commit -q -m "$PR_TITLE" || return 1
  local failed=0
  python3 .github/scripts/conventions.py pr || failed=1
  python3 .github/scripts/conventions.py sections || failed=1
  python3 .github/scripts/conventions.py tests "$BASE" || failed=1
  python3 .github/scripts/conventions.py lang --diff "$BASE" || failed=1
  ./gradlew --no-daemon --continue :lint-checks:test :app:testDebugUnitTest assembleDebug assembleRelease || failed=1
  return "$failed"
}

check 2>&1 | tee upkeep/full.log
status=${PIPESTATUS[0]}
grep -vE '^> Task [^ ]+( UP-TO-DATE| NO-SOURCE| FROM-CACHE)?$' upkeep/full.log | tail -n 300 > upkeep/check.log
exit "$status"
