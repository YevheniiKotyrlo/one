#include "../../source/packages/peach-engine/core-abi/native/PeachHostLoop.h"
#include "../../source/packages/peach-engine/native/frame/frame_policy.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>

namespace {
using peach::runtime::Scheduler;

// the main thread's clock, in ms
double now;
peach::host::Loop* loop;

bool nextFrame(double* nowSec, double* targetSec, double* intervalSec) {
  return peach::host::loopNextFrame(loop, nowSec, targetSec, intervalSec);
}

void expect(bool holds, const char* what, double hertz, double value) {
  if (holds) return;
  std::fprintf(stderr, "%s at %g Hz: %g\n", what, hertz, value);
  std::exit(1);
}

// what react renders, one of its components, and how long after its vsync a frame callback comes, in ms
constexpr double kWork = 200, kComponent = 0.3, kDelivery = 0.3;

struct Page {
  double hertz;
  // what a frame of it takes, in ms
  double frame = 1;
  bool moves = true;
  // the display gives no frame from here on
  double displayEnds = INFINITY;
};

struct Render {
  double late = 0, took = 0;
  int missed = 0;
};

// android's main thread. a frame callback comes for the first vsync after the last one's work, and a timer on a whole
// millisecond, one at least after it was set. what was ready first runs first
class MainThread {
 public:
  MainThread(const Scheduler& react, const Page& page) : react(react), page(page), refresh(1000 / page.hertz) {}

  Render render() {
    now = 0;
    peach::host::LoopHost host;
    host.user = this;
    host.displayNowMs = [] { return now; };
    host.armFrame = [](void* user, double delay) { static_cast<MainThread*>(user)->wanted = !std::isnan(delay); };
    host.turn = [](void* user, double vsync) {
      static_cast<MainThread*>(user)->turnsOfAFrame(vsync);
      return false;
    };
    host.frame = [](void* user, double) {
      const Page& page = static_cast<MainThread*>(user)->page;
      now += page.frame;
      peach::host::FrameResult result;
      if (page.moves) result.nextDueMs = INFINITY;
      return result;
    };
    loop = peach::host::loopCreate(nullptr, host, {[](uint32_t) {}, [](double, double, double) -> uint64_t { return 1; },
        [](uint32_t, uint64_t, double) {}, [](uint64_t) {}, [] {}});
    peach::host::loopRequestFrame(loop, peach::host::kFrameAnimation);
    react.schedule(3, now);
    generation = react.arm();
    while (left > 0 && now < kWork * 100) step();
    peach::host::loopDestroy(loop);
    result.took = left > 0 ? INFINITY : now - beginsAt;
    return result;
  }

 private:
  Scheduler react;
  const Page page;
  const double refresh;
  Render result;
  // the page has shown frames by the time react begins
  const double beginsAt = 3 * refresh + 1;
  double left = kWork, turnAt = beginsAt, askedAt = 0, lastVsync = 0;
  int generation = 0;
  bool wanted = false;

  void step() {
    const double vsync = (std::floor(askedAt / refresh) + 1) * refresh;
    const double callbackAt = wanted && vsync < page.displayEnds ? vsync + kDelivery : INFINITY;
    if (turnAt < callbackAt) {
      now = std::max(now, turnAt);
      turn();
      return;
    }
    result.late = std::max(result.late, now - callbackAt);
    result.missed += int(std::round((vsync - lastVsync) / refresh)) - 1;
    now = std::max(now, callbackAt);
    lastVsync = vsync;
    peach::host::loopFrame(loop, vsync, refresh);
    askedAt = now;
  }

  // a timer that is due, then what it left ready
  void turnsOfAFrame(double vsync) {
    double at, target = 0, interval;
    const bool given = nextFrame(&at, &target, &interval);
    const double away = target * 1000 - vsync;
    expect(now >= vsync + refresh || (given && std::abs(away - refresh) < 1e-6),
        "within a frame the next one is not a refresh away, in ms,", page.hertz, away);
    for (int turns = 0; turns < 2 && left > 0 && turnAt <= now; turns++) turn();
  }

  void turn() {
    if (react.begin(generation, now, true) == -2) {
      turnAt = std::ceil(now + std::max(1.0, std::floor(react.delayToFrame())));
      return;
    }
    // react asks after each component, and PeachBunScheduler reads the clock at every second question
    int asked = 0;
    do {
      now += kComponent;
      left -= kComponent;
    } while (left > 0 && !(++asked % 2 == 0 && react.yield(now)));
    react.finish(generation, left > 0 ? 3 : 1, now);
    turnAt = now;
  }
};

Render render(const Scheduler& react, const Page& page) { return MainThread(react, page).render(); }
}

int main() {
  const Scheduler react(2, nextFrame);
  for (const double hertz : {24, 48, 60, 90, 120, 144, 165, 240}) {
    const auto moving = render(react, {hertz});
    expect(moving.late == 0, "a frame callback waits for react, in ms,", hertz, moving.late);
    expect(moving.missed == 0, "vsyncs without a frame while react renders", hertz, moving.missed);
    expect(moving.took < kWork * 3, "react renders 200 ms beside an animation, in ms,", hertz, moving.took);
    const auto still = render(react, {.hertz = hertz, .moves = false});
    expect(still.took < kWork + 1, "react renders 200 ms on a page that stands still, in ms,", hertz, still.took);
    const auto unseen = render(react, {.hertz = hertz, .displayEnds = 3000 / hertz});
    expect(unseen.took < kWork * 3, "react renders 200 ms with the display off, in ms,", hertz, unseen.took);
    // the turns of a host that gives react no display to go by
    const auto blind = render(Scheduler(), {hertz});
    expect(blind.late > 5, "no frame callback waits for a turn of 16 ms, in ms,", hertz, blind.late);
  }
  // a frame of this page outlasts the refresh, and the next one comes at the vsync after
  const auto heavy = render(react, {.hertz = 120, .frame = 9});
  expect(heavy.late == 0, "a frame callback of a heavy page waits for react, in ms,", 120, heavy.late);
  expect(heavy.took < kWork * 3.5, "react renders 200 ms on a heavy page, in ms,", 120, heavy.took);
  std::puts("react renders between the display's frames, whatever its rate");
}
