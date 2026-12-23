# Android motion clock check

Run `tests/android-motion-clock/run.sh` with a C++20 compiler and a JDK installed.

- `MotionCheck.cpp` drives the actual host loop, built without JavaScript, on a simulated display from 24 to 240 Hz: over each change between two rates, motion has to move by the time its pictures are shown for, while the frame itself keeps its vsync's time.
- `DisplayLinkCheck.java` compiles the actual `PeachDisplayLink` over small JVM stubs of Android's `Choreographer` and `Handler`.

It cannot verify when a display shows a picture; record a trace on a device for that.
