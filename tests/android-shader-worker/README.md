# Android shader worker check

Run `tests/android-shader-worker/run.sh` with a C++20 compiler installed.

It compiles the actual `PeachShaderMailbox` and checks what the host thread and the shader worker rely on:

- a frame reaches the worker only once the window has drawn, a view that goes included;
- between two threads, whatever the worker takes over a frame, each draw finds the one handed over before it;
- a draw waits for frames alone, and no longer than the mailbox's patience after they were handed over.

It cannot verify the GPU or Android's render thread; trace a device for those.
