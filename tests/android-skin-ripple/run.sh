#!/bin/sh
set -eu

cd "$(dirname -- "$0")/../.."
android=source/packages/peach-engine/core-abi/android
tests=tests/android-skin-ripple
texture=tests/android-texture-view/stubs/android
work=$(mktemp -d "$tests/.work.XXXXXX")
trap 'rm -rf "$work"' EXIT HUP INT TERM

javac -d "$work" "$tests"/stubs/android/*/*.java tests/android-frame-loop/stubs/android/*/*.java \
  "$texture/content/Context.java" "$texture/graphics/SurfaceTexture.java" "$texture/os/Build.java" \
  "$texture/view/TextureView.java" "$android/PeachTextureView.java" "$android/PeachFrameLoop.java" \
  "$android/PeachSkinRipple.java" "$tests/SkinRippleCheck.java"
java -cp "$work" dev.peach.core.SkinRippleCheck
