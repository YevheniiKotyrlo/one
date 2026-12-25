#!/bin/sh
set -eu

cd "$(dirname -- "$0")/../.."
tests=tests/unshown-pictures
native=source/packages/peach-engine/native
work=$(mktemp -d "$tests/.work.XXXXXX")
trap 'rm -rf "$work"' EXIT HUP INT TERM

"${CXX:-c++}" -std=c++20 -Wall -I "$native" -I "$native/core" \
  "$tests/UnshownPicturesCheck.cpp" "$native/core/resources.cpp" -o "$work/check"
"$work/check"
