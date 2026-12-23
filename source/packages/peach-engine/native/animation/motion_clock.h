#ifndef PEACH_ANIMATION_MOTION_CLOCK_H_
#define PEACH_ANIMATION_MOTION_CLOCK_H_

#include <algorithm>
#include <cmath>
#include <utility>

namespace peach::animation {

// where motion stands on the display's clock. a display that changes its rate shows its pictures nearer together or
// further apart than their vsyncs, and motion moves by the time between the pictures
class MotionClock {
 public:
  // shown is when the display is to show the frame's picture, NaN where the platform does not say
  void frame(double vsync, double shown) {
    if (!std::isfinite(shown)) return rest();
    const double lead = shown - vsync;
    if (!std::exchange(moving_, true)) lead_ = lead - std::max(0.0, last_ - vsync);
    offset_ = std::max(lead - lead_, last_ - vsync);
    last_ = vsync + offset_;
  }
  // nothing moves until the next frame, so the wait for it is no step
  void rest() {
    moving_ = false;
    offset_ = 0;
  }
  double at(double time) const { return time + offset_; }

 private:
  bool moving_ = false;
  // of the first picture of what moves now
  double lead_ = 0;
  double offset_ = 0;
  double last_ = -INFINITY;
};

}  // namespace peach::animation

#endif
