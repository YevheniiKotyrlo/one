#include "../../source/packages/peach-engine/core-abi/android/PeachShaderMailbox.h"

#include <csignal>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <future>
#include <map>
#include <set>
#include <string>
#include <thread>
#include <tuple>
#include <unistd.h>

namespace {

// the vsync a frame was drawn for, none where its node has no window any more
struct Frame {
  int vsync = 0;
};
using Mailbox = peach::android::ShaderMailbox<int, Frame, int>;

void expect(const char* what, const std::string& expected, const std::string& actual) {
  if (expected == actual) return;
  std::fprintf(stderr, "%s: \"%s\", expected \"%s\"\n", what, actual.c_str(), expected.c_str());
  std::exit(1);
}

// the frames the worker takes, as node:vsync
std::string taken(Mailbox& mailbox) {
  Mailbox::Work work;
  mailbox.take(work);
  std::string frames;
  for (const auto& [node, frame] : std::map(work.frames.begin(), work.frames.end()))
    frames += std::to_string(node) + ":" + std::to_string(frame.vsync) + " ";
  return frames;
}

std::string due(Mailbox& mailbox) {
  const auto nodes = mailbox.due();
  std::string names;
  for (const int node : std::set(nodes.begin(), nodes.end())) names += std::to_string(node) + " ";
  return names;
}

void handsOver() {
  Mailbox mailbox;
  mailbox.submit(1, {1});
  mailbox.submit(2, {1});
  mailbox.prepare([](int) {});
  expect("frames taken before the window drew", "", taken(mailbox));
  expect("views told before the window drew", "", due(mailbox));
  mailbox.remove(2);
  expect("frames taken once a view went", "2:0 ", taken(mailbox));
  mailbox.present();
  expect("frames taken once the window drew", "1:1 ", taken(mailbox));
  expect("views told while the worker draws", "1 ", due(mailbox));
  mailbox.queued(1);
  expect("views told of a frame that came late", "1 ", due(mailbox));
  mailbox.submit(1, {2});
  mailbox.present();
  mailbox.queued(1);
  expect("views told of a frame drawn at once", "1 ", due(mailbox));
  expect("views told of it again", "", due(mailbox));
  expect("frames taken of the next vsync", "1:2 ", taken(mailbox));

  mailbox.submit(1, {3});
  mailbox.present();
  mailbox.submit(1, {4});
  mailbox.present();
  expect("frames a late worker takes", "1:4 ", taken(mailbox));

  Mailbox::Work work;
  mailbox.retire([] {});
  mailbox.stop();
  if (mailbox.take(work) || work.releases.size() != 1) {
    std::fputs("a stopped worker leaves a release behind\n", stderr);
    std::exit(1);
  }
}

// a shader draws a frame every so many vsyncs. a vsync's frame callback runs at 0, its window draws at
// 20 and the frames are handed over right after, or before the draw, and the worker takes cost(vsync)
// of a vsync's 100 for each. gives the age in vsyncs of the picture each draw shows, `.` where it finds
// none new
std::string pictures(int vsyncs, int every, bool afterDraw, const auto& cost) {
  constexpr int kVsync = 100, kDraw = 20;
  Mailbox mailbox;
  std::string shown;
  int drawing = 0, drawn = 0, waiting = 0;
  bool told = false, handed = false;
  const auto handOver = [&] {
    if (!mailbox.hasSubmitted()) return;
    mailbox.present();
    handed = true;
  };
  for (int time = kVsync; time < (vsyncs + 1) * kVsync; ++time) {
    const int vsync = time / kVsync, at = time % kVsync;
    if (at == 0) {
      told = !mailbox.due().empty();
      if (waiting && !told) expect("a view whose frame waits", "told", "not told");
      if (vsync % every == 0) mailbox.submit(1, {vsync});
      if (!afterDraw) handOver();
    }
    if (drawing && time >= drawn) {
      waiting = std::exchange(drawing, 0);
      mailbox.queued(1);
    }
    if (at == kDraw) {
      shown += told && waiting ? std::to_string(vsync - std::exchange(waiting, 0)) : ".";
      if (afterDraw) handOver();
    }
    if (!drawing && handed) {
      Mailbox::Work work;
      mailbox.take(work);
      drawing = work.frames.at(1).vsync;
      drawn = time + cost(drawing);
      handed = false;
    }
  }
  return shown;
}

void drawsEveryFrame() {
  const auto uneven = [](int vsync) { return vsync % 2 ? 10 : 40; };
  expect("pictures of a worker handed its frames before the draw", ".10.0.0.0.0.", pictures(12, 1, false, uneven));
  expect("pictures of an uneven worker", ".11111111111", pictures(12, 1, true, uneven));
  expect("pictures of a worker as slow as the display", ".11111111111", pictures(12, 1, true, [](int) { return 100; }));
  expect("pictures of a shader that draws now and then", ".......3....3..", pictures(15, 5, true, [](int) { return 250; }));
  uint32_t seed = 1029;
  const auto random = [&](int) { return int(1 + (seed = seed * 48271ull % 2147483647) % 100); };
  expect("pictures of a random worker", "." + std::string(4999, '1'), pictures(5000, 1, true, random));
  // pictures() fails by itself where a finished frame waits untold
  for (const int every : {1, 2, 3, 5}) pictures(5000, every, true, [&](int vsync) { return 4 * random(vsync); });
}

void crossesThreads() {
  constexpr int kVsyncs = 20000;
  Mailbox mailbox;
  int last = 0;
  std::thread worker([&] {
    Mailbox::Work work;
    while (mailbox.take(work)) {
      for (const auto& [node, frame] : work.frames) {
        last = frame.vsync;
        mailbox.queued(node);
      }
      for (const auto& release : work.releases) release();
    }
  });
  for (int vsync = 1; vsync <= kVsyncs; ++vsync) {
    mailbox.due();
    mailbox.submit(1, {vsync});
    mailbox.present();
  }
  std::promise<void> done;
  mailbox.retire([&] { done.set_value(); });
  done.get_future().wait();
  expect("the worker's last frame", std::to_string(kVsyncs), std::to_string(last));
  mailbox.stop();
  worker.join();
}
}

int main() {
  std::signal(SIGALRM, [](int) {
    constexpr char message[] = "the worker sleeps on what it was handed\n";
    std::ignore = write(STDERR_FILENO, message, sizeof message - 1);
    _exit(1);
  });
  alarm(20);
  handsOver();
  drawsEveryFrame();
  crossesThreads();
  std::puts("a shader's worker is handed every frame in time to be drawn");
}
