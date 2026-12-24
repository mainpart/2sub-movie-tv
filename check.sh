#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
source ./dependencies.sh
fetch json.jar 3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed \
  "$maven/org/json/json/20240303/json-20240303.jar"
tmp=$(mktemp -d)
trap 'find "$tmp" -depth -delete' EXIT
javac --release 8 -encoding UTF-8 -cp "$deps/jsoup.jar:$deps/json.jar" -d "$tmp" src/Api.java src/Filters.java src/Cue.java tests/Check.java
java -ea -cp "$tmp:$deps/jsoup.jar:$deps/json.jar" local.twosub.cinema.Check "$@"
