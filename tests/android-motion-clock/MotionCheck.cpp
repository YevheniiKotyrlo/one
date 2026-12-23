#include "../../source/packages/peach-engine/core-abi/native/PeachHostLoop.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>

namespace {
using peach::host::FrameResult;

void expect(double value, double expected, const char* what, double from, double to) {
  if (std::fabs(value - expected) < 1e-6) return;
  std::fprintf(stderr, "%s, from %g to %g Hz: %g ms, expected %g\n", what, from, to, value, expected);
  std::exit(1);
}

// a display that shows a frame's picture some of its refreshes after the vsync, at 0 where it never says when
struct Display {
  int latency;
  double vsync = 1000, shown = 0, period = 0;

  void refresh(double hertz, bool idle = false) {
    const double before = period;
    period = 1000 / hertz;
    if (idle) vsync += 500;
    // the next picture is a refresh after the last one, or later where its frame cannot begin that early
    else vsync = std::max(vsync + std::min(before, period), shown + period - latency * period);
    shown = vsync + latency * period;
  }
};

struct App {
  peach::host::Loop* loop;
  double frameTime = 0, motion = 0, due = NAN, delay = NAN;

  App() {
    peach::host::LoopHost host;
    host.user = this;
    host.armFrame = [](void* user, double delayMs) { static_cast<App*>(user)->delay = delayMs; };
    host.frame = [](void* user, double timeMs) {
      auto& app = *static_cast<App*>(user);
      app.frameTime = timeMs;
      app.motion = peach::host::loopMotionTime(app.loop, timeMs);
      return FrameResult{0, app.due};
    };
    loop = peach::host::loopCreate(nullptr, host, {[](uint32_t) {}, [](double, double, double) -> uint64_t { return 1; },
        [](uint32_t, uint64_t, double) {}, [](uint64_t) {}, [] {}});
  }
  ~App() { peach::host::loopDestroy(loop); }

  void frame(const Display& display, double dueMs, bool told = true) {
    due = dueMs;
    peach::host::loopFrame(loop, display.vsync, 0, told ? display.shown : NAN);
  }
};

constexpr double kEveryFrame = INFINITY;
constexpr double kRates[] = {24, 30, 48, 60, 80, 90, 120, 144, 165, 240};

// motion begins after a rest at one rate, and the display changes to another at its second picture and back later on
void changes(int latency, double from, double to) {
  Display display{latency};
  App app;
  display.refresh(from, true);
  app.frame(display, kEveryFrame);
  expect(app.motion, display.vsync, "motion began off its vsync", from, to);
  for (int picture = 1; picture < 60; ++picture) {
    const double shown = display.shown, motion = app.motion;
    display.refresh(picture < 30 ? to : from);
    app.frame(display, kEveryFrame);
    expect(app.motion - motion, display.shown - shown, "motion moved by another time than its picture was shown for", from, to);
    expect(app.frameTime, display.vsync, "the frame was given another time than its vsync's", from, to);
  }
}

void keepsTheVsync(double hertz) {
  Display display{2};
  App app;
  display.refresh(hertz, true);
  for (int picture = 0; picture < 60; ++picture, display.refresh(hertz)) {
    app.frame(display, kEveryFrame);
    expect(app.motion, display.vsync, "motion left the vsync of a display that keeps its rate", hertz, hertz);
  }
}

// a display that does not say when a picture is shown leaves motion on the vsync's clock
void untold(double from, double to) {
  Display display{2};
  App app;
  display.refresh(from, true);
  for (int picture = 0; picture < 60; ++picture, display.refresh(to)) {
    app.frame(display, kEveryFrame, false);
    expect(app.motion, display.vsync, "motion left the vsync with no picture's time to go by", from, to);
  }
}

// an app draws its first frame without a vsync, and nobody says when its picture is shown
void opens(double from, double to) {
  Display display{2};
  App app;
  display.refresh(from, true);
  app.frame(display, kEveryFrame, false);
  display.refresh(from);
  app.frame(display, kEveryFrame);
  expect(app.motion, display.vsync, "motion left the vsync after the first frame", from, to);
  for (int picture = 2; picture < 30; ++picture) {
    const double shown = display.shown, motion = app.motion;
    display.refresh(to);
    app.frame(display, kEveryFrame);
    expect(app.motion - motion, display.shown - shown, "motion moved by another time than its picture was shown for after the first frame", from, to);
  }
}

// what starts at rest starts at the clock's own time, and never before what moved last
void rests(double from, double to, double next) {
  Display display{2};
  App app;
  display.refresh(from, true);
  for (int picture = 0; picture < 5; ++picture, display.refresh(to)) app.frame(display, kEveryFrame);
  const double due = display.vsync + 40;
  app.frame(display, due);
  expect(app.delay, 40, "a frame due later was put off by another time than its own", from, to);
  const double last = app.motion;
  expect(peach::host::loopMotionTime(app.loop, display.vsync + 5), display.vsync + 5, "the clock was off at rest", from, to);
  display.refresh(next);
  app.frame(display, kEveryFrame);
  expect(app.motion, std::max(last, display.vsync), "motion ran backward over a rest", to, next);
}
}  // namespace

int main() {
  for (const double from : kRates) {
    keepsTheVsync(from);
    for (const double to : kRates) {
      for (const int latency : {1, 2, 3}) changes(latency, from, to);
      untold(from, to);
      opens(from, to);
      for (const double next : {from, to}) rests(from, to, next);
    }
  }
  std::puts("from 24 to 240 Hz and over each change between them, motion moves by the time its pictures are shown for");
}
