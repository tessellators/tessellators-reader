#!/usr/bin/env bash
# The app stays small: fails if the release APK is larger than 10 MB (10,000,000 bytes).
set -euo pipefail
limit=10000000
size=$(wc -c < "$1")
echo "$1: $size of at most $limit bytes"
[ "$size" -le "$limit" ] || { echo "The release APK is too large"; exit 1; }
