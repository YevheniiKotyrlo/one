# Control styles check

Run `tests/control-styles/run.sh` with Bun installed.

A form control takes a few values of its computed style, which holds every style of its element. The check reads real records and commits a real text field over a core that counts what is asked of it:

- the fields asked for come back as the whole record gives them, in its order, whatever text stands between them;
- nothing else is decoded, a text entry's string included;
- a text field takes its tint, text color, font size and line height from its style, and reads its own text back once after it wrote it.

It cannot measure what a commit costs. Change the values of 150 range inputs on a device for that.
