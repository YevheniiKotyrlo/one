#!/bin/sh
set -eu

cd "$(dirname -- "$0")/../.."
tests=tests/android-shown-pictures
loader=source/packages/peach-engine/core-abi/android/PeachImageLoader.java
work=$(mktemp -d "$tests/.work.XXXXXX")
trap 'rm -rf "$work"' EXIT HUP INT TERM

if ! grep -q 'class ShownPicture' "$loader"; then
  printf '%s\n' "An image is decoded at its own size, however small it is shown." >&2
  exit 1
fi

javac -Xlint:all,-options,-serial --release 17 -encoding UTF-8 -d "$work" \
  $(find "$tests/stubs" -name '*.java') "$tests/ShownPicturesCheck.java" "$loader"
java -cp "$work" dev.peach.core.ShownPicturesCheck
