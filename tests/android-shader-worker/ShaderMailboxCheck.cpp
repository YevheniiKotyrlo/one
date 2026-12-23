#include "../../source/packages/peach-engine/core-abi/android/PeachShaderMailbox.h"

#include <csignal>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <map>
#include <semaphore>
#include <string>
#include <thread>
#include <tuple>
#include <unistd.h>

namespace {
using namespace std::chrono_literals;

struct Frame {
  // 0 where its view's window went
  int vsync = 0;
};
using Mailbox = peach::android::ShaderMailbox<int, Frame, int>;

void expect(const std::string& what, const std::string& expected, const std::string& actual) {
  if (expected == actual) return;
  std::fprintf(stderr, "%s: \"%s\", expected \"%s\"\n", what.c_str(), actual.c_str(), expected.c_str());
  std::exit(1);
}

void handsOverOnceTheWindowDrew() {
  Mailbox mailbox(1h);
  // what the worker's next turn finds, a frame as node:vsync
  const auto finds = [&](const char* what, const std::string& expected) {
    const auto work = mailbox.take();
    std::string found;
    for (const auto& ready : work.preparations) ready(7);
    for (const auto& [node, frame] : std::map(work.frames.begin(), work.frames.end()))
      found += std::to_string(node) + ":" + std::to_string(frame.vsync) + " ";
    for (const auto& release : work.releases) release();
    expect(what, expected, found + (work.stopping ? "stop" : ""));
  };

  mailbox.submit(1, {1});
  mailbox.submit(2, {1});
  mailbox.remove(3);
  finds("a view that goes while the window draws", "3:0 ");
  mailbox.present();
  finds("the frames of the others, once it drew", "1:1 2:1 ");

  mailbox.submit(1, {2});
  mailbox.present();
  mailbox.submit(1, {3});
  mailbox.present();
  finds("a worker a vsync behind", "1:3 ");

  mailbox.submit(1, {4});
  mailbox.remove(1);
  mailbox.present();
  finds("a view that went before its frame was handed over", "1:0 ");
  mailbox.submit(1, {5});
  mailbox.present();
  mailbox.remove(1);
  finds("a view that went after", "1:0 ");

  int prepared = 0, released = 0;
  mailbox.prepare([&](int device) { prepared = device; });
  mailbox.retire([&] { ++released; });
  finds("a turn without frames", "");
  mailbox.retire([&] { ++released; });
  mailbox.stop();
  finds("the end", "stop");
  expect("the device prepared on, and the releases run", "7 2", std::to_string(prepared) + " " + std::to_string(released));
}

// frame callbacks back to back, beside a worker that now and then takes longer over a frame than a callback
void everyDrawTakesTheFrameBeforeIt() {
  Mailbox mailbox(1h);
  int queued = 0;
  std::thread worker([&] {
    uint32_t seed = 1203;
    for (;;) {
      const auto work = mailbox.take();
      if (work.stopping) return;
      seed = seed * 48271ull % 2147483647;
      if (seed % 64 == 0) std::this_thread::sleep_for(100us);
      for (const auto& [node, frame] : work.frames) queued = frame.vsync;
    }
  });
  for (int vsync = 1; vsync <= 20000; ++vsync) {
    mailbox.submit(1, {vsync});
    mailbox.settle();
    if (queued != vsync - 1)
      expect("the frame draw " + std::to_string(vsync) + " takes", std::to_string(vsync - 1), std::to_string(queued));
    mailbox.present();
  }
  mailbox.stop();
  worker.join();
}

// holds each of its turns until it is let go
class HeldWorker {
 public:
  explicit HeldWorker(Mailbox& mailbox) : thread_([&] {
    for (;;) {
      const auto work = mailbox.take();
      if (work.stopping) return;
      began_.release();
      goes_.acquire();
      for (const auto& [node, frame] : work.frames) queued = frame.vsync;
    }
  }) {}
  ~HeldWorker() { thread_.join(); }
  void awaitTurn() { began_.acquire(); }
  void letGo() { goes_.release(); }

  int queued = 0;

 private:
  std::counting_semaphore<> began_{0}, goes_{0};
  std::thread thread_;
};

void waitsForAWorkerAVsyncBehind() {
  Mailbox mailbox(1h);
  HeldWorker worker(mailbox);
  mailbox.submit(1, {1});
  mailbox.present();
  worker.awaitTurn();
  mailbox.submit(1, {2});
  mailbox.present();
  std::thread later([&] {
    worker.letGo();
    worker.awaitTurn();
    std::this_thread::sleep_for(100ms);
    worker.letGo();
  });
  mailbox.settle();
  expect("the frame a draw takes from a worker a vsync behind", "2", std::to_string(worker.queued));
  later.join();
  mailbox.stop();
}

void waitsForNothingElse() {
  Mailbox mailbox(1h);
  HeldWorker worker(mailbox);
  mailbox.submit(1, {1});
  mailbox.present();
  worker.awaitTurn();
  mailbox.prepare([](int) {});
  worker.letGo();
  worker.awaitTurn();
  // the worker is at the preparation, its frame queued
  mailbox.settle();
  worker.letGo();
  mailbox.stop();
}

void waitsOnlySoLong() {
  Mailbox mailbox(250ms);
  HeldWorker worker(mailbox);
  mailbox.submit(1, {1});
  mailbox.present();
  worker.awaitTurn();
  // the time runs from the hand-over, so one of these draws waits
  for (int draw = 0; draw < 200; ++draw) mailbox.settle();
  worker.letGo();
  mailbox.stop();
}
}

int main() {
  std::signal(SIGALRM, [](int) {
    constexpr char message[] = "a thread waits for what does not come\n";
    std::ignore = write(STDERR_FILENO, message, sizeof message - 1);
    _exit(1);
  });
  alarm(20);
  handsOverOnceTheWindowDrew();
  everyDrawTakesTheFrameBeforeIt();
  waitsForAWorkerAVsyncBehind();
  waitsForNothingElse();
  waitsOnlySoLong();
  std::puts("every draw takes the shader frame handed over before it");
}
