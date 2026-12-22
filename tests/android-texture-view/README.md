# Android TextureView JVM check

Run `tests/android-texture-view/run.sh` with a JDK installed.

The check compiles the actual `PeachTextureView` and runs vsyncs over small JVM stubs of Android's `TextureView` and `SurfaceTexture`: One's frame callback queues a frame, the window's traversal draws, then the posted messages run. It checks that each traversal draws the frame queued in its own vsync, and that a hidden view stops and resumes. The stubs cannot verify Android's render thread, the GPU or the native call that tells the view of a frame; trace a device for those.
