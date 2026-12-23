# Android TextureView check

Run `tests/android-texture-view/run.sh` with a JDK installed.

It compiles the actual `PeachTextureView` over small JVM stubs of Android's `TextureView` and `SurfaceTexture`: from Android 15 a view whose app draws at every vsync has to ask for the high frame rate with each frame, a lone frame for none, and before 15 no view may ask.

It cannot verify the rate a display then runs at; read `dumpsys SurfaceFlinger` on a device for that.
