#!/bin/sh
set -eu

cd "$(dirname -- "$0")/../.."
tests=tests/control-names
core=source/packages/peach-engine/native/core
work=$(mktemp -d "$tests/.work.XXXXXX")
trap 'rm -rf "$work"' EXIT HUP INT TERM

"${CXX:-c++}" -std=c++20 -o "$work/names" "$tests/NamesCheck.cpp" \
  "$core/dom/accessibility.cpp" "$core/accessibility/accessibility_record.cpp"
"$work/names"
