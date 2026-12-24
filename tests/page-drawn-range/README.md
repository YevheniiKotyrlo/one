# Page-drawn range check

Run `tests/page-drawn-range/run.sh` with Bun installed.

A range input with `appearance: none` is still the platform's slider, for its touches, its keys and its role, and the page draws it. The check commits a real range over a core that answers its computed style:

- on Android and on iOS alike, the slider is told to hide its track and thumb by that style alone, and shows them again without it;
- a range the page draws again as it did sends nothing.

It cannot see the slider. Put `<input type="range">` with `appearance: none` and a background on a page and drag across it for that.
