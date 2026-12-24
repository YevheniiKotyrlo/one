#!/bin/sh
set -eu

cd "$(dirname -- "$0")/../.."
bun test ./tests/page-drawn-range/range.test.ts
