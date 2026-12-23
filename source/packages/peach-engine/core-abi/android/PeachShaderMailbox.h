#pragma once

#include <condition_variable>
#include <functional>
#include <mutex>
#include <unordered_map>
#include <unordered_set>
#include <utility>
#include <vector>

namespace peach::android {

// what the host thread hands the shader worker, and which views the worker has queued a frame for.
// a vsync's frames wait here until the window has drawn: one queued sooner could replace the frame
// that draw was to take
template <typename Node, typename Frame, typename Device>
class ShaderMailbox {
 public:
  struct Work {
    // the newest frame of each node, an empty one where the node has no window any more
    std::unordered_map<Node, Frame> frames;
    std::vector<std::function<void(Device)>> preparations;
    // run once the frames are done with
    std::vector<std::function<void()>> releases;
  };

  // the host thread's, in its frame callback: the nodes the window's next draw may find a new frame of
  std::unordered_set<Node> due() {
    auto nodes = std::exchange(handed_, {});
    const std::lock_guard lock(mutex_);
    nodes.merge(queued_);
    queued_.clear();
    return nodes;
  }

  void submit(Node node, Frame frame) { submitted_.insert_or_assign(node, std::move(frame)); }

  bool hasSubmitted() const { return !submitted_.empty(); }

  // the host thread's, once the window has drawn
  void present() {
    post([this] {
      for (auto& [node, frame] : submitted_) {
        work_.frames.insert_or_assign(node, std::move(frame));
        handed_.insert(node);
      }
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
    post([this] { stopping_ = true; });
  }

  // the worker's: waits for work and takes all of it, false once the host has stopped it
  bool take(Work& work) {
    std::unique_lock lock(mutex_);
    posted_.wait(lock, [this] {
      return stopping_ || !work_.frames.empty() || !work_.preparations.empty() || !work_.releases.empty();
    });
    work = std::exchange(work_, {});
    return !stopping_;
  }

  // the worker's: the node's view has a new frame
  void queued(Node node) {
    const std::lock_guard lock(mutex_);
    queued_.insert(node);
  }

 private:
  void post(const auto& change) {
    {
      const std::lock_guard lock(mutex_);
      change();
    }
    posted_.notify_one();
  }

  // the host thread's
  std::unordered_map<Node, Frame> submitted_;
  std::unordered_set<Node> handed_;

  std::mutex mutex_;
  std::condition_variable posted_;
  Work work_;
  std::unordered_set<Node> queued_;
  bool stopping_ = false;
};
}
