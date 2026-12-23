#pragma once

#include <chrono>
#include <condition_variable>
#include <functional>
#include <mutex>
#include <unordered_map>
#include <utility>
#include <vector>

namespace peach::android {

// what the host thread hands the shader worker. a vsync's frames go to it once the window has drawn: queued
// sooner, one could replace the frame that draw was to take
template <typename Node, typename Frame, typename Device>
class ShaderMailbox {
 public:
  using Clock = std::chrono::steady_clock;
  struct Work {
    // the newest frame of each node, an empty one where its window went
    std::unordered_map<Node, Frame> frames;
    std::vector<std::function<void(Device)>> preparations;
    // run once no frame handed over before them is in use
    std::vector<std::function<void()>> releases;
    bool stopping = false;
  };

  // patience is how long the worker may keep the window from drawing, from when it was handed the frames
  explicit ShaderMailbox(Clock::duration patience) : patience_(patience) {}

  // the host thread's, in a frame callback
  void submit(Node node, Frame frame) { submitted_.insert_or_assign(node, std::move(frame)); }

  bool hasSubmitted() const { return !submitted_.empty(); }

  // the host thread's, before the window draws. right after a long callback the worker can still be at the
  // frames this draw is to take
  void settle() {
    std::unique_lock lock(mutex_);
    settled_.wait_until(lock, deadline_, [this] { return !queueing_; });
  }

  // the host thread's, once the window has drawn
  void present() {
    if (submitted_.empty()) return;
    post([this] {
      for (auto& [node, frame] : submitted_) work_.frames.insert_or_assign(node, std::move(frame));
      queueing_ = true;
      deadline_ = Clock::now() + patience_;
    });
    submitted_.clear();
  }

  void remove(Node node) {
    submitted_.erase(node);
    post([&] { work_.frames.insert_or_assign(node, Frame{}); });
  }

  void prepare(std::function<void(Device)> ready) {
    post([&] { work_.preparations.push_back(std::move(ready)); });
  }

  void retire(std::function<void()> release) {
    post([&] { work_.releases.push_back(std::move(release)); });
  }

  void stop() {
    post([this] { work_.stopping = true; });
  }

  // the worker's, which has queued every frame it took before once it asks for more
  Work take() {
    std::unique_lock lock(mutex_);
    if (work_.frames.empty()) {
      queueing_ = false;
      settled_.notify_one();
    }
    posted_.wait(lock, [this] { return hasWork_; });
    hasWork_ = false;
    return std::exchange(work_, {});
  }

 private:
  void post(const auto& change) {
    {
      const std::lock_guard lock(mutex_);
      change();
      hasWork_ = true;
    }
    posted_.notify_one();
  }

  const Clock::duration patience_;
  // the host thread's, until present()
  std::unordered_map<Node, Frame> submitted_;

  std::mutex mutex_;
  std::condition_variable posted_, settled_;
  Work work_;
  bool hasWork_ = false;
  // handed over and not queued yet
  bool queueing_ = false;
  Clock::time_point deadline_;
};
}
