#!/bin/sh
set -eu

cd "$(dirname -- "$0")/../.."
tests=tests/android-keyboard-moves
host=source/packages/peach-engine/core-abi/android
work=$(mktemp -d "$tests/.work.XXXXXX")
trap 'rm -rf "$work"' EXIT HUP INT TERM

if ! grep -A4 'public void stepped()' "$host/PeachActivity.java" | tr -d ' \n' |
  grep -q 'keyboardReports.deliver(false);requestFrame();frames.step();'; then
  printf '%s\n' "The page hears of the keyboard's step once the frame that shows it is over." >&2
  exit 1
fi

javac -Xlint:all,-options --release 17 -encoding UTF-8 -d "$work" \
  $(find "$tests/stubs" -name '*.java') "$tests/KeyboardMovesCheck.java" \
  "$host/PeachKeyboard.java" "$host/PeachReports.java" "$host/PeachFrameLoop.java"
java -cp "$work" dev.peach.core.KeyboardMovesCheck
