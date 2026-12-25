# Registered lengths check

Run `tests/registered-lengths/run.sh` with Bun and a C++20 compiler (`c++`, or the one `CXX` names).

`lengths.css` registers custom properties that hold lengths. The check styles pages with it and says:

- a length in `em`, `ch`, `lh`, `rem` or a container's unit is in pixels for the elements below the one that sets it, whatever their own font or container is, and so is a variable that takes it;
- a background whose length is animated is sampled with the lengths of its element;
- a length whose `em` waits on the `font-size` that reads it is invalid, as is one in `rem` on the root, and that `font-size` is the inherited one;
- `style()` compares what both values compute to, each measured by the container's own font, line height and containers, and does so again once one of them changes;
- `lh` is the line height of the element, or of its parent in a `font-size` and a `line-height`, and that of its font where the line height is `normal`.

It draws nothing. Open a page on a phone for that.
