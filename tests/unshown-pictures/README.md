# Unshown pictures check

Run `tests/unshown-pictures/run.sh` with a C++20 compiler installed (`CXX` names another than `c++`).

It builds the actual `resources.cpp` over stand-ins of the layout and the node table, and mounts and unmounts elements that show pictures:

- without a bound a picture goes with the last element that shows it, and the next element loads it again;
- within the bound its host sets, one that comes back is there at once, by its address and by its id, and its element hears that it loaded;
- past the bound the ones let go of first leave first, and a picture larger than the bound is not kept;
- one whose host gives no size, one that failed and one still loading go at once, and the load that is under way is cancelled;
- a bound of none lets every unshown picture go, and none that an element or a client holds;
- on 20,000 random runs a picture that is held is always there, and each one that leaves is dropped once.

It cannot verify what a host counts as a picture's size; read the memory of an app that scrolls a list of images on a phone for that.
