#!/usr/bin/env bash
# CUSTOM (CUSTOM.md #19): check the documents, sizes and references. Run it after every change:
#   bash scripts/check-custom.sh
# Exit code 0 = consistent, 1 = something is missing (listed), 2 = cannot run.
set -u

cd "$(dirname "$0")/.." || exit 2

DOC=CUSTOM.md

[ -f "$DOC" ] || { echo "CUSTOM.md not found"; exit 2; }

in_git=false
git rev-parse --is-inside-work-tree >/dev/null 2>&1 && in_git=true

if $in_git; then
  files=$(git ls-files)
else
  files=$(find . -type f -not -path './.git/*' -not -path '*/build/*' -not -path './core/src/foss/*' | sed 's|^\./||')
fi

status=0

# 4. size limits (CUSTOM.md #157)
INDEX_MAX=65536
DETAIL_MAX=40960
toobig=""
sz=$(wc -c < "$DOC" | tr -d ' ')
[ "$sz" -gt "$INDEX_MAX" ] && toobig="$toobig$DOC: $sz bytes (limit $INDEX_MAX)"$'\n'
if [ -d docs/custom ]; then
  while IFS= read -r f; do
    [ -z "$f" ] && continue
    sz=$(wc -c < "$f" | tr -d ' ')
    [ "$sz" -gt "$DETAIL_MAX" ] && toobig="$toobig$f: $sz bytes (limit $DETAIL_MAX)"$'\n'
  done < <(find docs/custom -type f -name '*.md' | sort)
fi
if [ -n "$toobig" ]; then
  echo "== file over its size limit: split it in the same commit (AGENTS.md rule 9) =="
  printf '%s' "$toobig"
  status=1
fi

# docs/v2 limits and cross-reference check
v2_status=0
for f in docs/v2/rules.md docs/v2/changes.md; do
  if [ ! -f "$f" ]; then
    echo "== required document missing: $f =="
    v2_status=1
  fi
done
if [ -f docs/v2/rules.md ] && [ -f docs/v2/changes.md ]; then
  check_v2_size() {
    local f="$1" limit="$2" size
    size=$(wc -c < "$f" | tr -d '[:space:]')
    if [ "$size" -gt "$limit" ]; then
      echo "== docs/v2 file over target size: $f: $size bytes (limit $limit) =="
      v2_status=1
    fi
  }
  check_v2_size docs/v2/rules.md 8192
  check_v2_size docs/v2/changes.md 22528
  for detail in docs/v2/details/*.md; do # rules.md: one detail file per feature number, 8 KB at most
    [ -f "$detail" ] && check_v2_size "$detail" 8192
  done
fi
if [ "$v2_status" -ne 0 ]; then status=1; fi

# 5. every CUSTOM.md #N / CUSTOM #N code reference is recorded in docs/custom or the v2 feature index
nocode=""
refs=$(printf '%s\n' "$files" \
  | grep -vE '^(core/src/foss/|\.idea/|scripts/|docs/custom/|\.github/[^/]+\.md$|(CUSTOM|CUSTOM_ARCHIVE|AGENTS|CLAUDE|GEMINI|README|CONTRIBUTING|PRIVACY_POLICY)\.md$|\.cursorrules$)' \
  | xargs -r grep -IhoE 'CUSTOM(\.md)? #[0-9]+[a-z]?([^A-Za-z0-9]|$)' 2>/dev/null \
  | sed -E 's/^CUSTOM(\.md)? #//; s/[^0-9a-z]*$//' | sort -u)
while IFS= read -r n; do
  [ -z "$n" ] && continue
  num=${n%%[a-z]*}
  suffix=${n#"$num"}
  name=$(printf '%03d%s' "$((10#$num))" "$suffix")
  if [ ! -f "docs/custom/$name.md" ] && ! grep -qE "^## $n\\. " CUSTOM_ARCHIVE.md 2>/dev/null \
    && ! grep -qE "^#$n([｜[:space:]]|$)" docs/v2/changes.md 2>/dev/null; then
    nocode="$nocode#$n (no docs/custom/$name.md)"$'\n'
  fi
done <<< "$refs"
if [ -n "$nocode" ]; then
  echo "== code mentions an entry number that has no detail file =="
  printf '%s' "$nocode"
  status=1
fi

# 6. docs/custom and the index agree
noindex=""
if [ -d docs/custom ]; then
  while IFS= read -r f; do
    [ -z "$f" ] && continue
    grep -qF "($f)" "$DOC" || noindex="$noindex$f (not linked from $DOC)"$'\n'
  done < <(find docs/custom -type f -name '*.md' | sort)
fi
while IFS= read -r l; do
  [ -z "$l" ] && continue
  [ -f "$l" ] || noindex="$noindex$l (linked from $DOC, but the file is gone)"$'\n'
done < <(grep -oE '\(docs/custom/[^)]+\)' "$DOC" | tr -d '()' | sort -u)
if [ -n "$noindex" ]; then
  echo "== docs/custom and the index of $DOC disagree =="
  printf '%s' "$noindex"
  status=1
fi

# 7. Warn about very large Kotlin files; this is informational and never changes status.
big_limit=${BIG_FILE_LINES:-2500}
case "$big_limit" in
  ''|*[!0-9]*) big_limit=2500 ;;
esac
big_files=""
while IFS= read -r f; do
  [ -n "$f" ] || continue
  [[ "$f" == *.kt ]] || continue
  [[ "$f" == core/src/foss/* ]] && continue
  [ -f "$f" ] || continue
  line_count=$(wc -l < "$f" | tr -d '[:space:]')
  if [ "$line_count" -gt "$big_limit" ]; then
    printf -v big_files '%s%s: %s\n' "$big_files" "$f" "$line_count"
  fi
done <<< "$files"
if [ -n "$big_files" ]; then
  echo "== warning: Kotlin file over $big_limit lines (not an error) =="
  printf '%s' "$big_files"
  echo "要改这些文件时，先沿现有分界拆出一块再加功能（AGENTS.md）。"
fi

# 8. Test sources vs workflow paths
TEST_RUNNER=scripts/run-custom-tests.sh
TEST_WORKFLOW=.github/workflows/test-custom.yaml
if [ -f "$TEST_RUNNER" ] && [ -f "$TEST_WORKFLOW" ]; then
  test_sources=$(grep -E '^[[:space:]]*"\$ROOT/.*\.kt"' "$TEST_RUNNER" \
    | sed -E 's|^[[:space:]]*"\$ROOT/||; s|".*$||' | sort -u)
  workflow_sources=$(grep -E "^[[:space:]]*-[[:space:]]*'[^']+\.kt'[[:space:]]*$" "$TEST_WORKFLOW" \
    | sed -E "s|^[[:space:]]*-[[:space:]]*'([^']+)'[[:space:]]*$|\\1|" | sort -u)
  missing_from_workflow=$(comm -23 <(printf '%s\n' "$test_sources") <(printf '%s\n' "$workflow_sources"))
  not_compiled=$(comm -13 <(printf '%s\n' "$test_sources") <(printf '%s\n' "$workflow_sources"))
  if [ -n "$missing_from_workflow" ] || [ -n "$not_compiled" ]; then
    echo "== test sources and test-custom.yaml paths disagree =="
    while IFS= read -r f; do
      [ -n "$f" ] && echo "$f (compiled by run-custom-tests.sh, missing from test-custom.yaml paths)"
    done <<< "$missing_from_workflow"
    while IFS= read -r f; do
      [ -n "$f" ] && echo "$f (in test-custom.yaml paths, not compiled by run-custom-tests.sh)"
    done <<< "$not_compiled"
    status=1
  fi
fi


# 9. Backup inventory completeness (#17).
python3 scripts/check-backup.py --self-test > /dev/null || { python3 scripts/check-backup.py --self-test; status=1; }
python3 scripts/check-backup.py || status=1

# 10. Enforce custom Kotlin file and function size ceilings.
python3 scripts/check-function-length.py || status=1

if [ "$status" -eq 0 ]; then
  echo "OK: documents, sizes and references fine."
fi

exit "$status"
