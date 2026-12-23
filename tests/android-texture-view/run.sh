#!/bin/sh
set -eu

cd "$(dirname -- "$0")/../.."
android=source/packages/peach-engine/core-abi/android
tests=tests/android-texture-view
work=$(mktemp -d "$tests/.work.XXXXXX")
trap 'rm -rf "$work"' EXIT HUP INT TERM

if grep -rnE '(^|[^[:alnum:]_])TextureView *(\(|\{|implements)' "$android" | grep -v '/PeachTextureView\.java:'; then
  printf '%s\n' 'Make it a PeachTextureView: a TextureView loses every other frame queued in the frame callback.' >&2
  exit 1
fi

javac -d "$work" "$tests"/stubs/android/*/*.java "$android/PeachTextureView.java" "$tests/TextureFrameCheck.java"
java -cp "$work" dev.peach.core.TextureFrameCheck

"${CXX:-c++}" -std=c++20 -pthread -o "$work/shader-mailbox" "$tests/ShaderMailboxCheck.cpp"
"$work/shader-mailbox"
