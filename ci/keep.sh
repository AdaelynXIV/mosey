#!/bin/bash
# Keeps the compiled files for good. GitHub deletes a build's own files after 90 days at most, but never what's
# attached to a release. This one is a draft, so only the repository's owner sees it.
#   keep.sh save FILE     replaces the copy
#   keep.sh restore FILE  gets it back. Fails if there's none, or if it isn't whole
set -euo pipefail
TAG=compiled-files
DIR=$(mktemp -d)
trap 'rm -rf "$DIR"' EXIT
file=$(realpath -m "$2")

release() {
    gh api --paginate "repos/$GITHUB_REPOSITORY/releases?per_page=100" --jq ".[]|select(.draft and .tag_name==\"$TAG\")|.id" | head -1
}
assets() {
    gh api --paginate "repos/$GITHUB_REPOSITORY/releases/$1/assets?per_page=100" --jq '.[]|"\(.id) \(.name)"'
}

id=$(release)
case $1 in
save)
    [ -n "$id" ] || id=$(gh api "repos/$GITHUB_REPOSITORY/releases" -F draft=true -f tag_name=$TAG -f name="Compiled files" \
        -f body="Makes the next build quick. The build replaces these by itself. Don't publish this, and don't delete it." --jq .id)
    old=$(assets "$id")
    # A release takes files of up to 2 GB. The new copy is all there before the old one goes.
    set=$(date +%Y%m%d%H%M%S)
    split -b 1900M -d "$file" "$DIR/$set.part"
    (cd "$DIR" && sha256sum "$set".part* > "$set.sums")
    for f in "$DIR/$set".part* "$DIR/$set.sums"; do
        curl -fsS --retry 5 --retry-all-errors -X POST -H "Authorization: Bearer $GH_TOKEN" -H "Content-Type: application/octet-stream" \
            -T "$f" "https://uploads.github.com/repos/$GITHUB_REPOSITORY/releases/$id/assets?name=$(basename "$f")" --output /dev/null
    done
    while read -r asset _; do
        [ -z "$asset" ] || gh api -X DELETE "repos/$GITHUB_REPOSITORY/releases/assets/$asset"
    done <<< "$old"
    ;;
restore)
    [ -n "$id" ] || { echo "There's no kept copy."; exit 1; }
    all=$(assets "$id")
    # The sums go up last, so a set that has them is whole.
    set=$(awk '$2 ~ /\.sums$/ {sub(/\.sums$/, "", $2); print $2}' <<< "$all" | sort | tail -1)
    [ -n "$set" ] || { echo "The kept copy isn't whole."; exit 1; }
    while read -r asset name; do
        case $name in "$set".*) gh api -H "Accept: application/octet-stream" "repos/$GITHUB_REPOSITORY/releases/assets/$asset" > "$DIR/$name" ;; esac
    done <<< "$all"
    (cd "$DIR" && sha256sum -c "$set.sums")
    cat "$DIR/$set".part* > "$file"
    ;;
esac
