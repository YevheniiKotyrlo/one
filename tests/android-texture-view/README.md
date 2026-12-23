# Android drawn frames check

Run `tests/android-texture-view/run.sh` with a JDK and a C++20 compiler installed.

It refuses a `TextureView` in `core-abi/android` that is no `PeachTextureView`, then runs two checks:

- `TextureFrameCheck.java` compiles the actual `PeachTextureView` over small JVM stubs of Android's `TextureView` and `SurfaceTexture` and runs vsyncs: One's frame callback queues a frame, the window's traversal draws, then the posted messages run. Each traversal has to draw the newest frame, once, whether the view is steady, hidden, resized or attached again, on a queue that drops a waiting frame and on one that keeps it. A still view of a dialog has to keep its picture once the dialog's window stopped and shows again. From Android 15 content that moves has to ask for the high frame rate, and before 15 for none.
- `ShaderMailboxCheck.cpp` runs the actual `PeachShaderMailbox` over a simulated clock and then between two threads: every frame a shader's worker finishes in time for a draw has to be in that draw, whatever each frame costs it.

They cannot verify Android's render thread, the GPU or the native calls between the two; trace a device for those.
