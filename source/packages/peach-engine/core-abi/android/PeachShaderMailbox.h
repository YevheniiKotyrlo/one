#pragma once

#include <condition_variable>
#include <functional>
#include <mutex>
#include <optional>
#include <unordered_map>
#include <unordered_set>
#include <utility>
#include <vector>

namespace peach::android {

// what the host thread hands the shader worker, and when the worker shows it. a vsync's frames are encoded
// while the window draws, and submitted and queued once it has drawn. queued sooner, one could replace the
// frame that draw was to take; submitted sooner, it would cost a second gpu interrupt, since a present
// submits too; encoded only then, it could miss the next draw
template <typename Node, typename Frame, typename Device>
class ShaderMailbox {
 public:
  using Frames = std::unordered_map<Node, Frame>;

  // the host thread's, in its frame callback: the nodes the window's next draw may find a new frame of
  std::unordered_set<Node> due() {
    auto nodes = std::exchange(handed_, {});
    const std::lock_guard lock(mutex_);
    nodes.merge(queued_);
    queued_.clear();
    return nodes;
  }

  // the host thread's, before the window draws
  void draw(Frames frames) {
    for (const auto& [node, frame] : frames) handed_.insert(node);
    post([&](Work& work) {
      for (auto& [node, frame] : frames) work.frames.insert_or_assign(node, std::move(frame));
      windowDrawing_ = true;
    });
  }

  bool windowDrawing() const { return windowDrawing_; }

  // the host thread's, once the window has drawn
  void windowDrew() {
    post([this](Work& work) {
      windowDrawing_ = false;
      work.windowDrew = true;
    });
  }

  void remove(Node node) {
    post([&](Work& work) { work.frames.insert_or_assign(node, std::nullopt); });
  }

  void prepare(std::function<void(Device)> ready) {
    post([&](Work& work) { work.preparations.push_back(std::move(ready)); });
  }

  // runs release once no frame handed over before it is in use
  void retire(std::function<void()> release) {
    post([&](Work& work) { work.releases.push_back(std::move(release)); });
  }

  void stop() {
    post([](Work& work) { work.stopping = true; });
  }

  // the worker thread's: waits for work and does it, false once the host has stopped it
  bool turn(auto& worker) {
    Work work;
    bool windowDrawing;
    {
      std::unique_lock lock(mutex_);
      posted_.wait(lock, [this] { return work_.posted; });
      work = std::exchange(work_, {});
      windowDrawing = windowDrawing_;
    }
    if (work.stopping) {
      encoded_.clear();
      worker.discard();
    } else {
      if (work.windowDrew) presentEncoded(worker);
      if (!work.preparations.empty()) {
        const auto& device = worker.device();
        for (const auto& ready : work.preparations) ready(device);
      }
      for (auto& [node, frame] : work.frames) {
        encoded_.erase(node);
        if (!frame) worker.remove(node);
        else if (worker.encode(node, *frame)) encoded_.emplace(node, std::move(*frame));
      }
      if (!windowDrawing) presentEncoded(worker);
    }
    work.frames.clear();
    for (const auto& release : work.releases) release();
    return !work.stopping;
  }

 private:
  struct Work {
    // the newest frame of each node, none where its window went
    std::unordered_map<Node, std::optional<Frame>> frames;
    std::vector<std::function<void(Device)>> preparations;
    std::vector<std::function<void()>> releases;
    bool windowDrew = false, stopping = false, posted = false;
  };

  void post(const auto& change) {
    {
      const std::lock_guard lock(mutex_);
      change(work_);
      work_.posted = true;
    }
    posted_.notify_one();
  }

  void presentEncoded(auto& worker) {
    for (const auto& [node, frame] : std::exchange(encoded_, {})) {
      if (!worker.present(node, frame)) continue;
      {
        const std::lock_guard lock(mutex_);
        queued_.insert(node);
      }
      // the host asks due() in the frame callback this brings
      frame.wake();
    }
  }

  // the host thread's
  std::unordered_set<Node> handed_;
  // the worker thread's: encoded, and not presented yet
  Frames encoded_;

  std::mutex mutex_;
  std::condition_variable posted_;
  Work work_;
  std::unordered_set<Node> queued_;
  bool windowDrawing_ = false;
};
}
