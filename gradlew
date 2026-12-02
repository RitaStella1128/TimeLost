#!/usr/bin/env bash
# Thin wrapper (no wrapper jar): this sandbox needs the local, in-process Gradle 8.14.3 setup
# used by SmartReply (~/workspace/smart-reply/app/README.md "ビルド"). Usage: ./gradlew assembleDebug
set -e
cd "$(dirname "$0")"
source "$HOME/workspace/smart-reply/tools/env.sh"
eval "$HOME/workspace/dvcam2003/tools/gradle-8.14.3/bin/gradle" "$@" $GFLAGS
