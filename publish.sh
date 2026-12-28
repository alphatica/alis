#!/usr/bin/env bash
set -e
export BRANCH
BRANCH=$(git rev-parse --abbrev-ref HEAD)
if [ "$BRANCH" = "private" ]; then
    echo "Private branch!"
    exit 1
fi

uncommitted=$(git status --porcelain --untracked-files=all)
if [ -n "$uncommitted" ]; then
    echo "Uncommitted files:" >&2
    echo "$uncommitted" >&2
    exit 1
fi

deploy_target="${DEPLOY_SSH_TARGET:-ubuntu@alphatica.com}"
deploy_port="${DEPLOY_SSH_PORT:-23}"
site_copy="../alphatica.com/web/src/public/downloads/alis.zip"

COPY_TO_DESKTOP=0 ./build-gui.sh
git push
rm -f alis.zip
cp studio/target/*-jar-with-dependencies.jar alis-studio/studio.jar
zip -r alis.zip alis-studio/

mkdir -p -- "$(dirname -- "$site_copy")"
cp -- alis.zip "$site_copy"
echo "Finished copying: $site_copy"

scp -P "$deploy_port" alis.zip "$deploy_target:alis.zip.upload"
ssh -p "$deploy_port" "$deploy_target" \
    "sudo install -d -m 0755 /var/www/html/downloads \
     && sudo install -m 0644 alis.zip.upload /var/www/html/downloads/.alis.zip.new \
     && sudo mv -f /var/www/html/downloads/.alis.zip.new /var/www/html/downloads/alis.zip \
     && rm -f alis.zip.upload"
echo "Uploaded"
rm -f alis.zip
