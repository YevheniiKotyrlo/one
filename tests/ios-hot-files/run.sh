#!/bin/sh
set -eu

cd "$(dirname -- "$0")/../.."
bun test ./tests/ios-hot-files/labels.test.ts
