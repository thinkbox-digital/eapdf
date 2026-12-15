#!/usr/bin/env bash
set -euo pipefail

version_tag='^v[0-9]+\.[0-9]+\.[0-9]+(-beta\.[0-9]+)?$'
if [[ ! "$RELEASE_TAG" =~ $version_tag ]]; then
  echo "::error::Unsupported release tag $RELEASE_TAG."
  exit 1
fi

repo="repos/$GITHUB_REPOSITORY"
releases_url="$repo/releases?per_page=100"
tag_commit_url="$repo/commits/refs/tags/$RELEASE_TAG"
notes=../notes/release-notes.md
title="EA-PDF Main ${RELEASE_TAG#v}"
prerelease=false
if [[ "$RELEASE_TAG" == *-* ]]; then prerelease=true; fi

test "$(sha256sum -- SHA256SUMS | cut -c1-64)" = "$VERIFIED_MANIFEST"
sha256sum --strict -c SHA256SUMS
mapfile -t files < <(cut -c 67- SHA256SUMS)
test "${#files[@]}" -eq "$(find . -maxdepth 1 -type f ! -name SHA256SUMS | wc -l)"
test "$(gh api "$tag_commit_url" --jq .sha)" = "$VERIFIED_COMMIT"

releases=$(gh api --paginate "$releases_url" --jq '.[] | [.id, .tag_name, (.immutable // false)] | @tsv')
superseded=()
candidate_id=
while IFS=$'\t' read -r id tag immutable; do
  [[ -n "$id" ]] || continue
  if [[ "$tag" == "$RELEASE_TAG" ]]; then
    if [[ -n "$candidate_id" ]]; then
      echo "::error::Multiple release entries exist for $RELEASE_TAG."
      exit 1
    fi
    candidate_id=$id
    continue
  fi
  if [[ ! "$tag" =~ $version_tag ]]; then
    echo "::error::Cannot determine the version of release $id (tag: $tag)."
    exit 1
  fi
  # GNU version sort orders a tilde before the corresponding stable version.
  highest=$(printf '%s\n' "${tag/-/\~}" "${RELEASE_TAG/-/\~}" | LC_ALL=C sort -V | tail -n 1)
  if [[ "$highest" != "${RELEASE_TAG/-/\~}" ]]; then
    echo "::error::Cannot publish $RELEASE_TAG while the newer release $tag exists."
    exit 1
  fi
  if [[ "$immutable" == true ]]; then
    echo "::error::Cannot delete immutable superseded release $tag."
    exit 1
  fi
  superseded+=("$id")
done <<< "$releases"

if [[ -z "$candidate_id" ]]; then
  options=(--repo "$GITHUB_REPOSITORY" --verify-tag --draft --title "$title" --notes-file "$notes")
  if [[ "$prerelease" == true ]]; then options+=(--prerelease); fi
  gh release create "${options[@]}" -- "$RELEASE_TAG"
  candidate_id=$(gh release view --repo "$GITHUB_REPOSITORY" "$RELEASE_TAG" --json databaseId --jq .databaseId)
fi
candidate_url="$repo/releases/$candidate_id"
candidate=$(gh api "$candidate_url")
jq -e --arg tag "$RELEASE_TAG" '.tag_name == $tag' <<< "$candidate" >/dev/null

# A draft may contain files from a previous verified build or an interrupted upload.
# Keep the manifest until the replacement files have all uploaded.
if [[ $(jq -r .draft <<< "$candidate") == true ]]; then
  expected=$(printf '%s\n' "${files[@]}" SHA256SUMS | jq -Rn '[inputs]')
  if ! jq -e --argjson expected "$expected" '
      [.assets[].name] as $present |
      ($present - $expected | length) == 0 and ($present | unique | length) == ($present | length)
    ' <<< "$candidate" >/dev/null; then
    echo "::error::Draft $RELEASE_TAG has unexpected or duplicate assets. Review the draft before publishing."
    exit 1
  fi

  for file in "${files[@]}" SHA256SUMS; do
    digest=$(sha256sum -- "$file" | cut -c1-64)
    if jq -e --arg name "$file" --arg digest "sha256:$digest" '
        any(.assets[]; .name == $name and .digest == $digest and .state == "uploaded")
      ' <<< "$candidate" >/dev/null; then
      continue
    fi
    gh api "$candidate_url" | jq -e --arg tag "$RELEASE_TAG" '.tag_name == $tag and .draft' >/dev/null
    echo "Staging verified draft asset $file"
    gh release upload --repo "$GITHUB_REPOSITORY" --clobber -- "$RELEASE_TAG" "$file"
  done
fi

download=$(mktemp -d "$RUNNER_TEMP/release-download.XXXXXXXX")
trap 'rm -rf -- "$download"' EXIT
gh release download --repo "$GITHUB_REPOSITORY" --dir "$download" -- "$RELEASE_TAG"
if ! cmp -- SHA256SUMS "$download/SHA256SUMS"; then
  echo "::error::Release $RELEASE_TAG does not have this run's verified checksum manifest."
  exit 1
fi
(cd "$download" && sha256sum --strict -c SHA256SUMS)
test "$(find "$download" -maxdepth 1 -type f | wc -l)" -eq "$(( ${#files[@]} + 1 ))"
test "$(gh api "$tag_commit_url" --jq .sha)" = "$VERIFIED_COMMIT"
test "$(gh release view --repo "$GITHUB_REPOSITORY" "$RELEASE_TAG" --json databaseId --jq .databaseId)" = "$candidate_id"

if [[ $(jq -r .draft <<< "$candidate") == true ]]; then
  gh api --method PATCH "$candidate_url" --field draft=false --field prerelease="$prerelease" \
    --raw-field name="$title" --field "body=@$notes" --jq .html_url
fi
gh api "$candidate_url" | jq -e --arg tag "$RELEASE_TAG" --argjson prerelease "$prerelease" '
    .tag_name == $tag and .draft == false and .prerelease == $prerelease
  ' >/dev/null
for id in "${superseded[@]}"; do
  gh api --method DELETE "$repo/releases/$id"
done
remaining=$(gh api --paginate "$releases_url" --jq '.[] | [.tag_name, .draft] | @tsv')
if [[ "$remaining" != "$RELEASE_TAG"$'\tfalse' ]]; then
  echo "::error::Expected $RELEASE_TAG to be the sole release entry."
  exit 1
fi
