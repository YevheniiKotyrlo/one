# Android shown pictures check

Run `tests/android-shown-pictures/run.sh` with a JDK installed.

`ShownPicturesCheck.java` drives the actual `PeachImageLoader` over small JVM stand-ins of Android's decoder and main thread, in which a picture is written as its size:

- a picture under 512 by 512 pixels is decoded by its load, and an element shows it at once;
- a larger one is decoded at the size it is shown, never on the main thread and never to more than 4096 by 4096 pixels;
- elements that show it at one size share a decode, and one that comes later takes the bitmap another shows;
- an element that grows asks for its last size and not for each on the way, and keeps its bitmap meanwhile;
- a decode no element waits for any more is not begun, and a load that ended gives nothing;
- an SVG is laid out in the box it is shown in and drawn at that box's pixels, a small one by its load, and each parse is released once;
- a bitmap is freed in the turn the last element that shows it goes, and an element whose picture changes draws the one before until the next is decoded.

It cannot verify what Android's decoder takes for a size; watch a list of images scroll on a phone for that.
