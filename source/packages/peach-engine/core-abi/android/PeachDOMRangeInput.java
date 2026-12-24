package dev.peach.core;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.widget.SeekBar;
import java.util.Collections;
import java.util.function.BiConsumer;

// an html range input as android's own slider. like the date input it counts the
// changes it sends, and takes a value back only once script has seen them all
final class PeachDOMRangeInput extends SeekBar implements SeekBar.OnSeekBarChangeListener {
  // the positions a range with no step, or too fine a one, slides through
  private static final int CONTINUOUS = 1000;

  private final BiConsumer<String, String> emit;
  private final Drawable thumb = getThumb(), track = getProgressDrawable();
  private int revision = -1, eventCount;
  private double value, min, unit;

  static final class Props {
    final int revision, acknowledged;
    final double value, min, max, step;
    final String label, valueText;
    final Integer tint;
    final boolean hidesControl, disabled;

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
      hidesControl = record.flag();
      disabled = record.flag();
    }
  }

  PeachDOMRangeInput(Context context, BiConsumer<String, String> emit) {
    super(context);
    this.emit = emit;
    setOnSeekBarChangeListener(this);
  }

  void configure(Props next) {
    if (next.hidesControl != (getThumb() == null)) hideControl(next.hidesControl);
    if (next.revision != revision) {
      revision = next.revision;
      eventCount = 0;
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
      setThumbTintList(ColorStateList.valueOf(next.tint));
    }
    setEnabled(!next.disabled);
  }

  // the page draws the track and the thumb of a range with appearance: none, which this still moves
  private void hideControl(boolean hidden) {
    setThumb(hidden ? null : thumb);
    setProgressDrawable(hidden ? null : track);
    setSystemGestureExclusionRects(Collections.emptyList());
    // a slider places its thumb as it takes a size
    onSizeChanged(getWidth(), getHeight(), getWidth(), getHeight());
    refreshDrawableState();
  }

  // android keeps the back gesture off its own thumb. the page's can stand anywhere in the input
  @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
    super.onSizeChanged(width, height, oldWidth, oldHeight);
    if (getThumb() == null)
      setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, width, height)));
  }

  // one color fades without a layer of its own
  @Override public boolean hasOverlappingRendering() {
    return getThumb() != null || getBackground() instanceof PeachBackground;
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
