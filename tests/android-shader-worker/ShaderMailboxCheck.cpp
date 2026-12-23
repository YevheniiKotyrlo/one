#include "../../source/packages/peach-engine/core-abi/android/PeachShaderMailbox.h"

#include <algorithm>
#include <csignal>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <functional>
#include <future>
#include <set>
#include <string>
#include <thread>
#include <tuple>
#include <unistd.h>

namespace {

struct Frame {
  int vsync = 0;
  std::function<void()> wake = [] {};
};
using Mailbox = peach::android::ShaderMailbox<int, Frame, int>;

void expect(const std::string& what, const std::string& expected, const std::string& actual) {
  if (expected == actual) return;
  std::fprintf(stderr, "%s: \"%s\", expected \"%s\"\n", what.c_str(), actual.c_str(), expected.c_str());
  std::exit(1);
}

// writes down what a turn of the worker does, a frame as node:vsync
struct Recorder {
  std::string done;

  int device() { return 7; }
  bool encode(int node, const Frame& frame) { return note("encode", node, frame); }
  bool present(int node, const Frame& frame) { return note("present", node, frame); }
  void remove(int node) { done += "remove " + std::to_string(node) + ". "; }
  void discard() { done += "discard. "; }

  bool note(const char* what, int node, const Frame& frame) {
    done += std::string(what) + " " + std::to_string(node) + ":" + std::to_string(frame.vsync) + ". ";
    return true;
  }
};

void keepsItsOrder() {
  Mailbox mailbox;
  Recorder worker;
  const auto turn = [&](const char* what, const std::string& expected) {
    worker.done.clear();
    mailbox.turn(worker);
    expect(what, expected, worker.done);
  };
  // what the window's next draw would be told, each of it once
  const auto told = [&] {
    const auto nodes = mailbox.due();
    std::string names = "tell";
    for (const int node : std::set(nodes.begin(), nodes.end())) names += " " + std::to_string(node);
    return names + ". ";
  };
  const auto frame = [&](int vsync) {
    return Frame{vsync, [&] { worker.done += told(); }};
  };

  mailbox.draw({{1, frame(1)}});
  turn("while the window draws", "encode 1:1. ");
  expect("views told while the worker holds a frame", "tell 1. ", told());
  expect("views told of it again", "tell. ", told());
  mailbox.windowDrew();
  turn("once the window drew", "present 1:1. tell 1. ");
  expect("views told of a presented frame again", "tell. ", told());

  mailbox.draw({{1, frame(2)}});
  mailbox.windowDrew();
  turn("a worker that wakes after the window drew", "encode 1:2. present 1:2. tell 1. ");
  expect("views told of a frame handed over and presented again", "tell. ", told());

  mailbox.draw({{1, frame(3)}});
  turn("the next vsync", "encode 1:3. ");
  mailbox.windowDrew();
  mailbox.draw({{1, frame(4)}});
  turn("a worker a vsync behind", "present 1:3. tell 1. encode 1:4. ");
  mailbox.windowDrew();
  turn("and its next turn", "present 1:4. tell 1. ");

  mailbox.draw({{1, frame(5)}});
  mailbox.windowDrew();
  mailbox.draw({{1, frame(6)}});
  turn("a frame never encoded gives way to the newer one", "encode 1:6. ");
  mailbox.remove(2);
  turn("a view that goes presents nothing of the others", "remove 2. ");
  mailbox.windowDrew();
  turn("the others' frames", "present 1:6. tell 1. ");

  mailbox.draw({{1, frame(7)}});
  turn("a frame encoded", "encode 1:7. ");
  mailbox.remove(1);
  mailbox.retire([&] { worker.done += "release. "; });
  turn("its view goes", "remove 1. release. ");
  mailbox.windowDrew();
  turn("nothing of it is presented", "");

  mailbox.prepare([&](int device) { worker.done += "prepare on " + std::to_string(device) + ". "; });
  mailbox.draw({{1, frame(8)}});
  turn("a device is ready before its frames", "prepare on 7. encode 1:8. ");
  mailbox.retire([&] { worker.done += "release. "; });
  mailbox.stop();
  worker.done.clear();
  if (mailbox.turn(worker)) expect("a stopped worker", "ends", "goes on");
  expect("the end", "discard. release. ", worker.done);
}

// a phone's screen, 100 to a vsync, and the shader worker beside it. a frame callback takes callback(vsync) and hands
// over a frame, the window takes the newest queued one 5 into its draw of 20, and the worker encodes a frame in
// cost(vsync) and presents it in 5. while the worker is at something the host goes on, and while it has nothing to
// do the clock jumps
class Screen {
 public:
  Screen(int every, std::function<int(int)> callback, std::function<int(int)> cost)
      : every_(every), callback_(std::move(callback)), cost_(std::move(cost)) {}

  // the age in vsyncs of the picture each draw takes, `.` where it finds none new
  std::string pictures(int vsyncs) {
    vsyncs_ = vsyncs;
    begin(1);
    for (;;) {
      while (!posted_ && next_) step();
      if (!posted_) return shown_;
      posted_ = false;
      mailbox_.turn(*this);
    }
  }

  int device() { return 0; }
  bool encode(int, const Frame& frame) {
    pass(cost_(frame.vsync));
    return true;
  }
  bool present(int, const Frame& frame) {
    if (drawing_ && frame.vsync == vsync_)
      expect("a frame handed over at " + std::to_string(vsync_), "presented once its window drew", "presented before");
    pass(5);
    waiting_ = frame.vsync;
    return true;
  }
  void remove(int) {}
  void discard() {}

 private:
  void begin(int vsync) {
    vsync_ = vsync;
    at(std::max(vsync * 100, now_) + callback_(vsync), [this] {
      told_ = !mailbox_.due().empty();
      if (waiting_ && !told_) expect("a view whose frame waits at " + std::to_string(vsync_), "told", "not told");
      if (vsync_ % every_ == 0) {
        mailbox_.draw({{1, Frame{vsync_}}});
        posted_ = drawing_ = true;
      }
      at(now_ + 5, [this] {
        shown_ += told_ && waiting_ ? std::to_string(vsync_ - std::exchange(waiting_, 0)) : ".";
        at(now_ + 15, [this] {
          if (mailbox_.windowDrawing()) {
            mailbox_.windowDrew();
            posted_ = true;
            drawing_ = false;
          }
          if (vsync_ < vsyncs_) begin(vsync_ + 1);
        });
      });
    });
  }

  void at(int time, std::function<void()> next) {
    time_ = time;
    next_ = std::move(next);
  }
  void step() {
    now_ = std::max(now_, time_);
    std::exchange(next_, nullptr)();
  }
  void pass(int duration) {
    const int until = now_ + duration;
    while (next_ && time_ <= until) {
      now_ = time_;
      std::exchange(next_, nullptr)();
    }
    now_ = until;
  }

  const int every_;
  const std::function<int(int)> callback_, cost_;
  Mailbox mailbox_;
  std::string shown_;
  std::function<void()> next_;
  int vsyncs_ = 0, vsync_ = 0, now_ = 0, time_ = 0, waiting_ = 0;
  bool posted_ = false, told_ = false, drawing_ = false;
};

void showsEveryFrame() {
  const auto always = [](int cost) { return [cost](int) { return cost; }; };
  uint32_t seed = 1203;
  const auto random = [&](int most) {
    return [&seed, most](int) { return int(1 + (seed = seed * 48271ull % 2147483647) % most); };
  };
  const auto everyOther = [](int vsync) { return vsync % 2 ? 80 : 10; };
  expect("pictures of a page at rest", ".11111111111", Screen(1, always(5), always(25)).pictures(12));
  expect("pictures of a page whose every other callback is long", ".11111111111", Screen(1, everyOther, always(25)).pictures(12));
  expect("pictures of a shader that draws now and then", ".....1....1....", Screen(5, everyOther, always(25)).pictures(15));
  // whatever the callbacks take, a worker that encodes and presents as quickly as the window draws is in time for the next one
  expect("pictures under random callbacks", "." + std::string(4999, '1'), Screen(1, random(160), random(15)).pictures(5000));
  // a slower one is late now and then, and Screen fails by itself where a frame waits untold or goes out too soon
  for (const int every : {1, 2, 3, 5}) Screen(every, random(160), random(400)).pictures(5000);
}

void crossesThreads() {
  constexpr int kVsyncs = 20000;
  struct Last {
    int vsync = 0;
    int device() { return 0; }
    bool encode(int, const Frame&) { return true; }
    bool present(int, const Frame& frame) {
      vsync = frame.vsync;
      return true;
    }
    void remove(int) {}
    void discard() {}
  } last;
  Mailbox mailbox;
  std::thread worker([&] {
    while (mailbox.turn(last)) {}
  });
  for (int vsync = 1; vsync <= kVsyncs; ++vsync) {
    mailbox.due();
    mailbox.draw({{1, Frame{vsync}}});
    if (mailbox.windowDrawing()) mailbox.windowDrew();
  }
  std::promise<void> done;
  mailbox.retire([&] { done.set_value(); });
  done.get_future().wait();
  mailbox.stop();
  worker.join();
  expect("the last frame presented", std::to_string(kVsyncs), std::to_string(last.vsync));
}
}

int main() {
  std::signal(SIGALRM, [](int) {
    constexpr char message[] = "the worker sleeps on what it was handed\n";
    std::ignore = write(STDERR_FILENO, message, sizeof message - 1);
    _exit(1);
  });
  alarm(20);
  keepsItsOrder();
  showsEveryFrame();
  crossesThreads();
  std::puts("every shader frame encoded in time is in the window's next draw");
}
