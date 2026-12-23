# Android frame rate check

Run `tests/android-frame-rate/run.sh` with a JDK installed.

It compiles the actual `PeachTextureView` and `PeachWindowRate` over small JVM stubs of Android's views, window and main thread. From Android 15 a view whose app draws at every vsync has to ask for the high rate with each frame, and for none with a lone one. Before that the window has to ask for the display's highest rate as the app begins to move, once however long it moves, and take it back a second after.

It cannot verify the rate a display then runs at; read a trace or `dumpsys SurfaceFlinger` on a device for that.
