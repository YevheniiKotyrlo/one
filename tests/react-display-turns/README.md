# React's turns check

Run `tests/react-display-turns/run.sh` with a C++20 compiler installed.

It refuses a phone or desktop host that gives React's scheduler no frame clock. Then it runs the actual host loop and scheduler on a simulated Android main thread, from 24 to 240 Hz, while React renders a transition of 200 ms:

- beside an animation no frame callback waits for a turn of React's, and no vsync goes without a frame;
- a page that stands still, one whose frames outlast the refresh and one the display gives no more frames leave React the time that is free.

React asks for the time after each component there; `test:react-runtime` in `source/packages/one-v3` checks that One's reconciler does. Neither can verify the refresh interval Android reports, nor what a frame costs; trace a device for those.
