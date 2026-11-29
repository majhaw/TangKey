#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
base="${1:?base SHA required}"
head="${2:?head SHA required}"
# Compare both actual base and branch delta, not merely the presence of a file.
for ref in "$base" "$head"; do
  [[ "$ref" =~ ^[0-9a-f]{40}$ ]] || { echo "Invalid commit SHA"; exit 1; }
  git cat-file -e "$ref^{commit}"
done
snapshot=docs/DEVELOPMENT_STATE.md
if git diff --quiet "$base" "$head" -- "$snapshot" || git diff --quiet "$base...$head" -- "$snapshot"; then
  echo "::error::Update $snapshot with actual evidence, risks and next actions for this PR"
  exit 1
fi
for file in AGENTS.md docs/ROADMAP.md docs/DEVELOPMENT_STATE.md docs/DECISIONS.md docs/QUALIFICATION.md; do
  git cat-file -e "$head:$file"
done
record="$(git show "$head:$snapshot")"
for section in 'Snapshot' 'Verified baseline' 'Open work' 'Decisions and risks' 'Next actions' 'Maintainer action'; do
  grep -Fxq "## $section" <<< "$record" || { echo "::error::Missing snapshot section: $section"; exit 1; }
done
grep -Fq 'issues/21' <<< "$record" || { echo "::error::Missing live checkpoint link"; exit 1; }
echo "Development continuity snapshot changed and required sections present."
