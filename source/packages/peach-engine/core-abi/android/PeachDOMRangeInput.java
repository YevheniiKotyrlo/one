package dev.peach.core;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.MotionEvent;
import android.view.TouchDelegate;
import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;
import java.util.Arrays;
import java.util.Collections;
import java.util.function.BiConsumer;

// an html range input as android's own slider. like the date input it counts the
// changes it sends, and takes a value back only once script has seen them all
final class PeachDOMRangeInput extends SeekBar implements SeekBar.OnSeekBarChangeListener {
  // the positions a range with no step, or too fine a one, slides through
  private static final int CONTINUOUS = 1000;

  private final BiConsumer<String, String> emit;
  private int revision = -1, eventCount;
  private double value, min, unit;
  private boolean tinted, hidesTrack;
  // the thumb the page draws, or null for the platform's
  private double[] thumb;

  static final class Props {
    final int revision, acknowledged;
    final double value, min, max, step;
    final String label, valueText;
    final Integer tint;
    final boolean hidesTrack, disabled;
    final double[] thumb;

    Props(PeachContainerRecord record) {
      revision = (int) record.number();
      acknowledged = (int) record.number();
      value = record.number();
      min = record.number();
      max = record.number();
      step = record.number();
      label = record.string("");
      valueText = record.string("");
      tint = record.color();
      hidesTrack = record.flag();
      int values = record.count();
      thumb = values == 0 ? null : new double[values];
      for (int index = 0; index < values; index++) thumb[index] = record.number();
      disabled = record.flag();
    }
  }

  PeachDOMRangeInput(Context context, BiConsumer<String, String> emit) {
    super(context);
    this.emit = emit;
    setOnSeekBarChangeListener(this);
  }

  void configure(Props next) {
    if (next.revision != revision) {
      revision = next.revision;
      // a view that takes another's place counts on from what script has seen
      eventCount = next.acknowledged;
      value = next.value;
    } else if (next.acknowledged >= eventCount) value = next.value;
    final double span = next.max - next.min;
    min = next.min;
    unit = next.step > 0 && span / next.step <= 100_000 ? next.step : span / CONTINUOUS;
    setMax((int) Math.floor(span / unit + 1e-9));
    setProgress((int) Math.round((value - min) / unit));
    setContentDescription(next.label);
    if (Build.VERSION.SDK_INT >= 30) setStateDescription(next.valueText.isEmpty() ? null : next.valueText);
    if (next.tint != null) {
      setProgressTintList(ColorStateList.valueOf(next.tint));
      if (next.thumb == null) setThumbTintList(ColorStateList.valueOf(next.tint));
    }
    if (next.hidesTrack && !hidesTrack) setProgressDrawable(null);
    hidesTrack = next.hidesTrack;
    if (next.thumb != null && !Arrays.equals(next.thumb, thumb)) drawThumb(next.thumb);
    tinted = next.tint != null;
    setEnabled(!next.disabled);
  }

  // the values of peach_node_slider_thumb
  private void drawThumb(double[] values) {
    thumb = values;
    float density = getResources().getDisplayMetrics().density;
    int width = (int) Math.round(values[0] * density), height = (int) Math.round(values[1] * density);
    float radiusX = (float) values[2] * density, radiusY = (float) values[3] * density;
    GradientDrawable drawn = null;
    if (width > 0 && height > 0) {
      drawn = new GradientDrawable();
      drawn.setSize(width, height);
      drawn.setCornerRadii(new float[] {radiusX, radiusY, radiusX, radiusY, radiusX, radiusY, radiusX, radiusY});
      drawn.setColor((int) (long) values[5]);
      if (values[4] > 0) drawn.setStroke(Math.max(1, (int) Math.round(values[4] * density)), (int) (long) values[6]);
    }
    setThumb(drawn);
    // css keeps the thumb's edges inside the track. a slider maps a touch to the length between its paddings
    setThumbOffset(width / 2);
    setPadding(width / 2, 0, width / 2, 0);
    if (getBackground() instanceof RippleDrawable) setBackground(null);
    // a slider places its thumb as it takes a size
    onSizeChanged(getWidth(), getHeight(), getWidth(), getHeight());
    if (isAttachedToWindow()) reachThumb();
  }

  @Override protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    reachThumb();
  }

  private void reachThumb() {
    if (thumb == null || !(getParent() instanceof ViewGroup)) return;
    ViewGroup parent = (ViewGroup) getParent();
    if (!(parent.getTouchDelegate() instanceof ThumbReach)) parent.setTouchDelegate(new ThumbReach(parent));
  }

  // a page's thumb can be higher than its input, and android hands a view no touch outside its own box
  private static final class ThumbReach extends TouchDelegate {
    private final ViewGroup parent;
    private PeachDOMRangeInput held;

    ThumbReach(ViewGroup parent) {
      super(new Rect(), parent);
      this.parent = parent;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
      int action = event.getActionMasked();
      if (action == MotionEvent.ACTION_DOWN) held = thumbAt(event.getX(), event.getY());
      if (held == null) return false;
      float x = held.getX(), y = held.getY();
      event.offsetLocation(-x, -y);
      boolean handled = held.dispatchTouchEvent(event);
      event.offsetLocation(x, y);
      if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) held = null;
      return handled;
    }

    private PeachDOMRangeInput thumbAt(float x, float y) {
      for (int index = parent.getChildCount() - 1; index >= 0; index--) {
        View child = parent.getChildAt(index);
        if (!(child instanceof PeachDOMRangeInput)) continue;
        PeachDOMRangeInput input = (PeachDOMRangeInput) child;
        if (input.thumb != null && input.getThumb() != null
            && input.getThumb().getBounds().contains((int) (x - child.getX()), (int) (y - child.getY()))) return input;
      }
      return null;
    }
  }

  // android keeps the back gesture off its thumb. a page that shows none here draws one anywhere in the input
  @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
    super.onSizeChanged(width, height, oldWidth, oldHeight);
    if (thumb != null && Build.VERSION.SDK_INT >= 29)
      setSystemGestureExclusionRects(getThumb() == null
          ? Collections.singletonList(new Rect(0, 0, width, height)) : Collections.emptyList());
  }

  // a tint list or a track taken off does not come back, and a tint colors the page's thumb too, so each such change is a new view
  static boolean shows(View view, Props props) {
    if (props == null) return !(view instanceof PeachDOMRangeInput);
    if (!(view instanceof PeachDOMRangeInput)) return false;
    PeachDOMRangeInput shown = (PeachDOMRangeInput) view;
    return (props.tint != null || !shown.tinted) && (props.hidesTrack || !shown.hidesTrack)
        && (props.thumb == null) == (shown.thumb == null);
  }

  @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
    if (!fromUser) return;
    final double next = min + progress * unit;
    if (next == value) return;
    value = next;
    eventCount++;
    emit.accept("change", "{\"value\":" + next + ",\"eventCount\":" + eventCount
        + ",\"revision\":" + revision + "}");
  }

  @Override public void onStartTrackingTouch(SeekBar bar) {}

  @Override public void onStopTrackingTouch(SeekBar bar) {}
}
