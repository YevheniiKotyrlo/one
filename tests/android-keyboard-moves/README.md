# Android keyboard moves check

Run `tests/android-keyboard-moves/run.sh` with a JDK installed.

`KeyboardMovesCheck.java` drives the actual `PeachKeyboard`, `PeachReports` and `PeachFrameLoop` with a keyboard that opens and closes. It runs over JVM stubs and takes the keyboard's step where Android does: after the display's callbacks and before the draw, as input where a finger drags the keyboard, and before Android 11 as one of those callbacks. A movement starts amid a draw, with its first step.

- Each picture of a keyboard that moves shows what follows it at the keyboard's own place.
- No refresh has two frames, the one a movement starts in included, and none begins amid a draw. An animation beside the keyboard has all of its frames, a keyboard that a finger holds still asks for none, and neither does one that rests.
- The page hears of every report once and in the order it was sent.
- On 5,000 random runs for each place of the step the same holds, with keyboards turned around or moved at once, several of a finger's steps in a refresh, windows that hide and frames held back.

It also reads that `PeachActivity` tells the page of a step before it begins the frame. It cannot verify when a phone draws its keyboard; film a bar that stands on one for that.
