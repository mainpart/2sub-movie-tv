#!/usr/bin/env bash
# Sourced by build.sh and check.sh. Only verified files enter the classpath.
deps=build/deps
mkdir -p "$deps"
fetch() {
  local name="$1" digest="$2" url="$3" tmp
  if [[ -f "$deps/$name" ]] && echo "$digest  $deps/$name" | shasum -a 256 -c - >/dev/null 2>&1; then
    return
  fi
  tmp=$(mktemp "$deps/.download.XXXXXX")
  curl --proto '=https' --proto-redir '=https' -fsSL --retry 3 --max-time 90 "$url" -o "$tmp"
  echo "$digest  $tmp" | shasum -a 256 -c - >/dev/null
  mv "$tmp" "$deps/$name"
}

maven=https://repo.maven.apache.org/maven2
fetch jsoup.jar 5be1ccd3228ae5fd6eed1bd6d827bac2bc65b91c20e9957d16ea65f739f15302 \
  "$maven/org/jsoup/jsoup/1.18.3/jsoup-1.18.3.jar"
