#!/bin/sh
# the repo checks that fail a push, cheap enough to run on every commit
cd "$(git rev-parse --show-toplevel)" || exit 1
python3 checks/quality.py || exit 1
python3 checks/strings.py || exit 1
python3 checks/docs.py || exit 1
python3 checks/web_resources.py || exit 1
