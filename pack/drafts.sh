#!/bin/bash
# Deletes the packed parts (draft releases made by parts.yml) nobody needs any more.
# Stays: what pack/PARTS names on any branch or in the newest release, whatever is younger than 7 days, and every other release.
# Needs all branches and tags fetched. "drafts.sh delete" deletes, anything else only says what it would do.
set -euo pipefail
days=7
latest=$(gh api "repos/$GH_REPO/releases/latest" --jq .tag_name)
used=
while read -r ref; do
  [ "$ref" != refs/remotes/origin/HEAD ] || continue
  # A branch from before pack/PARTS has none.
  [ -n "$(git ls-tree --name-only "$ref" pack/PARTS)" ] || continue
  read -r name _ < <(git show "$ref:pack/PARTS")
  [[ $name =~ ^parts-[0-9a-f]{8}$ ]] || { echo "$ref: pack/PARTS not understood, nothing deleted"; exit 1; }
  used+=" $name "; echo "in use: $name  ${ref#refs/}"
done < <(git for-each-ref --format='%(refname)' refs/remotes/origin; echo "refs/tags/$latest")
main=$(git show refs/remotes/origin/main:pack/PARTS | cut -d' ' -f1)
list=$(gh api --paginate "repos/$GH_REPO/releases?per_page=100" --jq '.[] | select(.draft and .name == "Packed parts") | "\(.id) \(.tag_name) \(.created_at)"')
grep -q " $main " <<< "$list" || { echo "the parts of main are not in the list, nothing deleted"; exit 1; }
old=$(date -u -d "$days days ago" +%s)
while read -r id name made; do
  [[ $id =~ ^[0-9]+$ && $name =~ ^parts-[0-9a-f]{8}$ ]] || { echo "stays: $name (another name)"; continue; }
  if [[ $used == *" $name "* ]]; then echo "stays: $name (in use)"
  elif [ "$(date -u -d "$made" +%s)" -gt "$old" ]; then echo "stays: $name (younger than $days days)"
  elif [ "${1:-}" = delete ]; then gh api -X DELETE "repos/$GH_REPO/releases/$id"; echo "deleted: $name"
  else echo "would delete: $name"; fi
done <<< "$list"
