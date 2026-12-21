#!/bin/bash
# Publish only the static shell from a tested Git commit.
set -euo pipefail
sha=$(git rev-parse --verify "${1:-HEAD}^{commit}")
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
remote=$(git remote get-url origin)
git init -q -b gh-pages "$work"
git -C "$work" remote add origin "$remote"
if git ls-remote --exit-code origin refs/heads/gh-pages >/dev/null; then
    git -C "$work" fetch -q origin gh-pages
    git -C "$work" update-ref refs/heads/gh-pages FETCH_HEAD
fi
mkdir "$work/site"
git archive "$sha:web" | tar -xf - -C "$work/site"
sed -Ei "s/loop-v[0-9]+/loop-$sha/" "$work/site/sw.js"
grep -Fq "loop-$sha" "$work/site/sw.js"
touch "$work/.nojekyll"
cat > "$work/index.html" <<'HTML'
<!doctype html>
<meta charset="utf-8">
<title>Loop</title>
<meta http-equiv="refresh" content="0;url=https://loop.polarisworks.duckdns.org/">
<a href="https://loop.polarisworks.duckdns.org/">Open Loop</a>
HTML
git -C "$work" add .nojekyll index.html site
git -C "$work" -c user.name="$(git config user.name)" -c user.email="$(git config user.email)" commit -qm "Publish Loop $sha"
git -C "$work" push origin HEAD:gh-pages
