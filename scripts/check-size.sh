#!/usr/bin/env bash
# Running smoothly comes before size, but not at any price: fails if the release APK is larger than 50 MB (50,000,000 bytes).
set -euo pipefail
limit=50000000
size=$(wc -c < "$1")
echo "$1: $size of at most $limit bytes"
[ "$size" -le "$limit" ] || { echo "The release APK is too large"; exit 1; }
