package android.graphics;

import java.util.ArrayList;

// one pixel's center, painted as a canvas would without smoothing edges
public final class Canvas {
  private interface Clip { boolean contains(double x, double y); }

  private final double x, y;
  private final ArrayList<ArrayList<Clip>> saved = new ArrayList<>();
  private ArrayList<Clip> clips = new ArrayList<>();
  public final double[] pixel = new double[4];

  public Canvas(double x, double y) {
    this.x = x;
    this.y = y;
  }

  public int save() {
    saved.add(new ArrayList<>(clips));
    return saved.size() - 1;
  }

  public void restoreToCount(int count) {
    clips = saved.get(count);
    while (saved.size() > count) saved.remove(saved.size() - 1);
  }

  public boolean clipPath(Path path) { return clips.add((x, y) -> path.contains(x, y, null)); }
  public boolean clipOutPath(Path path) { return clips.add((x, y) -> !path.contains(x, y, null)); }
  public boolean clipRect(RectF rect) { return clips.add((x, y) -> in(rect.left, rect.top, rect.right, rect.bottom)); }
  public boolean clipOutRect(Rect rect) { return clips.add((x, y) -> !in(rect.left, rect.top, rect.right, rect.bottom)); }
  public void translate(float x, float y) { throw new UnsupportedOperationException(); }
  public void drawBitmap(Bitmap bitmap, Rect source, RectF box, Paint paint) { throw new UnsupportedOperationException(); }
  public void drawPath(Path path, Paint paint) { if (path.contains(x, y, paint)) paint(paint); }
  public void drawRect(Rect rect, Paint paint) { drawRect(rect.left, rect.top, rect.right, rect.bottom, paint); }
  public void drawRect(RectF rect, Paint paint) { drawRect(rect.left, rect.top, rect.right, rect.bottom, paint); }

  public void drawRect(float left, float top, float right, float bottom, Paint paint) {
    double half = paint.style == Paint.Style.STROKE ? paint.strokeWidth / 2 : 0;
    if (!in(left - half, top - half, right + half, bottom + half)) return;
    if (half == 0 || !in(left + half, top + half, right - half, bottom - half)) paint(paint);
  }

  private boolean in(double left, double top, double right, double bottom) {
    return x > left && x < right && y > top && y < bottom;
  }

  private void paint(Paint paint) {
    for (Clip clip : clips) if (!clip.contains(x, y)) return;
    Color.over(pixel, paint.getColor());
  }
}
