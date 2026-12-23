# Android shader worker check

Run `tests/android-shader-worker/run.sh` with a C++20 compiler installed.

It compiles the actual `PeachShaderMailbox` and drives it three ways:

- step by step, comparing what each turn of the worker does and in which order;
- against a simulated screen, where a frame callback, the window's draw and the worker's encoding each take a time of their own: whatever the callbacks take, a worker as quick as the window's draw has to have each frame in the next one, and no frame may be presented before the window drew its own vsync;
- between two threads.

It cannot verify the GPU or Android's render thread; trace a device for those.
