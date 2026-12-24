# Android box background check

Run `tests/android-box-background/run.sh` with a JDK installed.

It compiles the actual `PeachBackground` over JVM stubs of `android.graphics` that paint one point at a time. Boxes with solid borders of one or several widths and colors, opaque and seen through, with square, round and mixed corners, have to show at every sampled point what CSS paints there. The frames of a color transition, which give a box its border again beside its next color, have to draw it again without a new shape. A box that grows has to keep the picture it shows, and ask it for the size it has by then. The stub of `Path` has no `op`, so a border cut out on the main thread does not compile.

It cannot verify edges between pixels or what a device's GPU takes to draw a box; record one for that.
