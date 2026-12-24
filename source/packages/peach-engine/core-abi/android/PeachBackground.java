package dev.peach.core;

import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.IntFunction;

// what a box paints around its content. a box keeps the one it has, since most frames of a transition
// change its color alone, and a draw makes its shapes again only once something changed them
final class PeachBackground extends Drawable {
  private static final int SOLID = 0;
  private static final int DASHED = 1;
  private static final int DOTTED = 2;
  private static final int BORDER = 2;
  private static final int DOUBLE = 3;
  private static final int BOX_SHADOW = 7;
  private static final int GRADIENT = 8;
  private static final int IMAGE = 15;
  private static final int TEXT_CLIP = 1 << 8;
  private static final int BORDER_AREA_CLIP = 1 << 9;
  private static final int NEAREST = 1 << 10;
  private static final int RADIAL = 1;
  private static final int CONIC = 2;
  // each layer, border and shadow as a kind, a length and its values
  static native double[] read(long core, long node);
  static native double blur(long core, long node);
  private final Paint fill = new Paint();
  private final Path shape = new Path();
  private float[] radii;
  private Paint outlinePaint;
  private float outlineWidth, outlineOffset;
  private int outlineStyle;
  private double[] layers;
  private float density;
  private ArrayList<TileLayer> tiles = new ArrayList<>();
  // widths, colors and style
  private double[] border;
  // box shadows: x, y, blur sigma, spread, rgba, inset
  private final ArrayList<double[]> shadows = new ArrayList<>();
  // the padding box inside the border, where inset shadows draw
  private final RectF paddingBox = new RectF();
  private final float[] paddingCorners = new float[8];
  private boolean shaped;
  private Path[] borderPaths;
  private Path contentClip;
  private Paint[] borderPaints;
  // a rounded border whose sides have colors of their own, which each of its paths clips
  private Path ring;

  PeachBackground() { fill.setColor(Color.TRANSPARENT); }

  // zoom is how many times larger than its layout the box is drawn
  void setLayers(double[] next, float density, float zoom, IntFunction<PeachImageLoader.Picture> images,
                 PeachImageLoader loader) {
    if (Arrays.equals(layers, next) && this.density == density) return;
    layers = next;
    this.density = density;
    ArrayList<TileLayer> before = tiles;
    tiles = new ArrayList<>();
    border = null;
    shadows.clear();
    for (int index = 0; layers != null && index < layers.length;) {
      int flags = (int) layers[index++];
      int length = (int) layers[index++];
      int offset = index;
      index += length;
      if ((flags & (TEXT_CLIP | BORDER_AREA_CLIP)) != 0) continue;
      if (flags == BORDER && length == 21) {
        border = Arrays.copyOfRange(layers, offset, index);
        continue;
      }
      if (flags == BOX_SHADOW && length == 9) {
        shadows.add(Arrays.copyOfRange(layers, offset, index));
        continue;
      }
      if ((flags & ~NEAREST) == IMAGE) {
        PeachImageLoader.Picture picture = images.apply((int) layers[offset]);
        if (picture == null) continue;
        boolean nearest = (flags & NEAREST) != 0;
        TileLayer layer = null;
        for (int at = 0; layer == null && at < before.size(); at++)
          if (before.get(at).shows(picture, nearest)) layer = before.remove(at);
        if (layer == null) layer = new PictureLayer(picture, nearest, zoom, loader);
        layer.place(layers, offset + 1, length == 13 ? offset + 9 : -1);
        tiles.add(layer);
      } else if (flags == GRADIENT) {
        int count = (int) layers[offset + 4];
        int extra = length - 5 - count * 5;
        int shape = (extra & 1) != 0 ? (int) layers[offset + 5 + count * 5] : 0;
        int[] colors = new int[count];
        float[] positions = new float[count];
        int stopOffset = offset + 5;
        for (int stop = 0; stop < count; stop++, stopOffset += 5) {
          positions[stop] = (float) layers[stopOffset];
          colors[stop] = Color.argb((float) layers[stopOffset + 4], (float) layers[stopOffset + 1],
              (float) layers[stopOffset + 2], (float) layers[stopOffset + 3]);
        }
        TileLayer layer = new GradientLayer(colors, positions, offset, shape);
        layer.place(layers, (extra & 8) != 0 ? stopOffset + (extra & 1) : -1, (extra & 4) != 0 ? index - 4 : -1);
        tiles.add(layer);
      }
    }
    for (TileLayer gone : before) gone.end();
    for (TileLayer tile : tiles) tile.layOut(getBounds());
    shaped = false;
    invalidateSelf();
  }

  // one tile, repeated over the box
  private abstract static class TileLayer {
    final Paint paint = new Paint();
    double[] values;
    float tileWidth, tileHeight;
    private int tile, clip;
    private final RectF clipped = new RectF();
    private float firstX, firstY, stepX, stepY;
    private int columns, rows;

    abstract void tileChanged();
    abstract void drawTile(Canvas canvas, float x, float y);
    boolean shows(PeachImageLoader.Picture picture, boolean nearest) { return false; }
    void setZoom(float zoom) {}
    void end() {}

    // where in the values its tiles and its clip start, -1 for none
    void place(double[] values, int tile, int clip) {
      this.values = values;
      this.tile = tile;
      this.clip = clip;
    }

    void layOut(Rect bounds) {
      float width = bounds.width();
      float height = bounds.height();
      clipped.set(bounds);
      if (clip >= 0) {
        clipped.top += height * values[clip];
        clipped.right -= width * values[clip + 1];
        clipped.bottom -= height * values[clip + 2];
        clipped.left += width * values[clip + 3];
      }
      if (tile < 0) {
        firstX = bounds.left;
        firstY = bounds.top;
        tileWidth = width;
        tileHeight = height;
        columns = rows = 1;
      } else {
        firstX = bounds.left + width * (float) values[tile];
        firstY = bounds.top + height * (float) values[tile + 1];
        tileWidth = width * (float) values[tile + 2];
        tileHeight = height * (float) values[tile + 3];
        columns = (int) values[tile + 4];
        rows = (int) values[tile + 5];
        stepX = width * (float) values[tile + 6];
        stepY = height * (float) values[tile + 7];
      }
      tileChanged();
    }

    void draw(Canvas canvas) {
      int restore = canvas.save();
      canvas.clipRect(clipped);
      for (int row = 0; row < rows; row++)
        for (int column = 0; column < columns; column++)
          drawTile(canvas, firstX + column * stepX, firstY + row * stepY);
      canvas.restoreToCount(restore);
    }
  }

  // a box that changes its size keeps the picture it shows, which decodes again only for more pixels
  private final class PictureLayer extends TileLayer {
    private final PeachImageLoader.Picture picture;
    private final PeachImageLoader loader;
    private final PeachImageLoader.ShownPicture shown;
    private final boolean nearest;
    private final RectF destination = new RectF();
    private float zoom;
    private Bitmap bitmap;

    PictureLayer(PeachImageLoader.Picture picture, boolean nearest, float zoom, PeachImageLoader loader) {
      this.picture = picture;
      this.nearest = nearest;
      this.zoom = zoom;
      this.loader = loader;
      paint.setFilterBitmap(!nearest);
      shown = loader.new ShownPicture(decoded -> {
        bitmap = decoded;
        invalidateSelf();
      });
    }

    @Override boolean shows(PeachImageLoader.Picture picture, boolean nearest) {
      return this.picture == picture && this.nearest == nearest;
    }

    @Override void setZoom(float next) {
      if (zoom == next) return;
      zoom = next;
      tileChanged();
    }

    @Override void end() { shown.end(); }

    @Override void tileChanged() {
      if (tileWidth > 0 && tileHeight > 0)
        shown.show(nearest ? loader.ownSize(picture) : loader.size(picture, tileWidth, tileHeight, zoom));
    }

    @Override void drawTile(Canvas canvas, float x, float y) {
      if (bitmap == null) return;
      destination.set(x, y, x + tileWidth, y + tileHeight);
      canvas.drawBitmap(bitmap, null, destination, paint);
    }
  }

  private static final class GradientLayer extends TileLayer {
    private final int[] colors;
    private final float[] positions;
    private final int gradient, shape;

    GradientLayer(int[] colors, float[] positions, int gradient, int shape) {
      this.colors = colors;
      this.positions = positions;
      this.gradient = gradient;
      this.shape = shape;
      paint.setFilterBitmap(false);
    }

    @Override void tileChanged() {
      float x0 = tileWidth * (float) values[gradient];
      float y0 = tileHeight * (float) values[gradient + 1];
      float x1 = tileWidth * (float) values[gradient + 2];
      float y1 = tileHeight * (float) values[gradient + 3];
      if (colors.length == 1 || (x0 == x1 && y0 == y1)) {
        paint.setShader(null);
        paint.setColor(colors[colors.length - 1]);
      } else {
        paint.setColor(Color.BLACK);
        paint.setShader(gradientShader(x0, y0, x1, y1));
      }
    }

    // a radial record's second point is the center plus both radii; a conic one's points
    // along the angle where the sweep starts
    private Shader gradientShader(float x0, float y0, float x1, float y1) {
      if (shape == 0) return new LinearGradient(x0, y0, x1, y1, colors, positions, Shader.TileMode.CLAMP);
      Matrix matrix = new Matrix();
      Shader shader;
      if (shape == RADIAL) {
        shader = new RadialGradient(x0, y0, x1 - x0, colors, positions, Shader.TileMode.CLAMP);
        matrix.setScale(1, (y1 - y0) / (x1 - x0), x0, y0);
      } else {
        shader = new SweepGradient(x0, y0, colors, positions);
        matrix.setRotate((float) Math.toDegrees(Math.atan2(y1 - y0, x1 - x0)), x0, y0);
      }
      shader.setLocalMatrix(matrix);
      return shader;
    }

    @Override void drawTile(Canvas canvas, float x, float y) {
      int saved = canvas.save();
      canvas.translate(x, y);
      canvas.drawRect(0, 0, tileWidth, tileHeight, paint);
      canvas.restoreToCount(saved);
    }
  }

  void setZoom(float zoom) { for (TileLayer tile : tiles) tile.setZoom(zoom); }

  void end() { for (TileLayer tile : tiles) tile.end(); }

  void setColor(int color) {
    if (fill.getColor() == color) return;
    fill.setColor(color);
    invalidateSelf();
  }

  void setRadii(float[] next, float density) {
    if (next != null) for (int i = 0; i < 4; i++) next[i] *= density;
    if (Arrays.equals(radii, next)) return;
    radii = next;
    fill.setAntiAlias(radii != null);
    shaped = false;
    invalidateSelf();
  }

  void setOutline(float width, float offset, int color, int style) {
    if (width <= 0 || Color.alpha(color) == 0) {
      if (outlinePaint != null) {
        outlinePaint = null;
        invalidateSelf();
      }
      return;
    }
    if (outlinePaint != null && outlineWidth == width && outlineOffset == offset
        && outlinePaint.getColor() == color && outlineStyle == style) return;
    if (outlinePaint == null) outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    outlineWidth = width;
    outlineOffset = offset;
    outlineStyle = style;
    outlinePaint.setStyle(Paint.Style.STROKE);
    outlinePaint.setColor(color);
    strokeStyle(outlinePaint, style, style == DOUBLE && width >= 3 ? Math.round(width / 3) : width);
    invalidateSelf();
  }

  @Override protected void onBoundsChange(Rect bounds) {
    for (TileLayer tile : tiles) tile.layOut(bounds);
    shaped = false;
  }

  // the padding box a border leaves, which clipped content stays inside. null without a border
  Path contentClip() {
    updateShape();
    return contentClip;
  }

  private void updateShape() {
    if (shaped) return;
    shaped = true;
    Rect bounds = getBounds();
    shape.rewind();
    if (radii != null) shape.addRoundRect(new RectF(bounds), new float[] {
        radii[0], radii[0], radii[1], radii[1], radii[2], radii[2], radii[3], radii[3]
    }, Path.Direction.CW);
    updateBorder(bounds);
  }

  private void updateBorder(Rect bounds) {
    borderPaths = null;
    borderPaints = null;
    contentClip = null;
    ring = null;
    paddingBox.setEmpty();
    if (bounds.isEmpty()) return;
    float[] widths = new float[4];
    if (border != null) for (int side = 0; side < 4; side++) widths[side] = (float) border[side] * density;
    RectF outer = new RectF(bounds);
    float[] corners = new float[8];
    if (radii != null) {
      // overlapping radii shrink by one factor, as css and Skia round rects do
      float scale = Math.min(1, Math.min(
          Math.min(outer.width() / (radii[0] + radii[1]), outer.width() / (radii[3] + radii[2])),
          Math.min(outer.height() / (radii[0] + radii[3]), outer.height() / (radii[1] + radii[2]))));
      for (int corner = 0; corner < 4; corner++) corners[corner * 2] = corners[corner * 2 + 1] = radii[corner] * scale;
    }
    RectF inner = paddingBox;
    inner.set(outer.left + widths[3], outer.top + widths[0], outer.right - widths[1], outer.bottom - widths[2]);
    float[] innerCorners = paddingCorners;
    for (int corner = 0; corner < 4; corner++) {
      innerCorners[corner * 2] = Math.max(0, corners[corner * 2] - widths[corner == 0 || corner == 3 ? 3 : 1]);
      innerCorners[corner * 2 + 1] = Math.max(0, corners[corner * 2 + 1] - widths[corner < 2 ? 0 : 2]);
    }
    if (border == null) return;
    contentClip = new Path();
    if (!inner.isEmpty()) contentClip.addRoundRect(inner, innerCorners, Path.Direction.CW);
    boolean sameWidths = true, sameColors = true;
    int first = 0;
    while (first < 3 && widths[first] <= 0) first++;
    for (int side = 0; side < 4; side++) {
      sameWidths &= widths[side] == widths[0];
      sameColors &= widths[side] <= 0 || sideColor(side) == sideColor(first);
    }
    int style = (int) border[20];
    // one line along the middle draws all of a solid border whose corners are square or at least as round as
    // it is wide
    boolean square = true, lined = !inner.isEmpty();
    for (float corner : corners) {
      square &= corner == 0;
      lined &= corner == 0 || corner >= widths[0];
    }
    if (sameWidths && sameColors && (style != SOLID || lined)) {
      float width = widths[0];
      int lines = style == DOUBLE && width >= 3 ? 2 : 1;
      float stroke = lines == 2 ? Math.round(width / 3) : width;
      borderPaths = new Path[lines];
      borderPaints = new Paint[lines];
      for (int line = 0; line < lines; line++) {
        float inset = line == 0 ? stroke / 2 : width - stroke / 2;
        RectF centerline = new RectF(outer);
        centerline.inset(inset, inset);
        float[] curve = new float[8];
        for (int index = 0; index < 8; index++) curve[index] = Math.max(0, corners[index] - inset);
        borderPaths[line] = new Path();
        borderPaths[line].addRoundRect(centerline, curve, Path.Direction.CW);
        borderPaints[line] = new Paint(Paint.ANTI_ALIAS_FLAG);
        borderPaints[line].setStyle(Paint.Style.STROKE);
        borderPaints[line].setColor(sideColor(0));
        strokeStyle(borderPaints[line], style, stroke);
      }
      return;
    }
    if (!square || inner.isEmpty()) {
      Path whole = new Path();
      whole.setFillType(Path.FillType.EVEN_ODD);
      whole.addRoundRect(outer, corners, Path.Direction.CW);
      whole.addPath(contentClip);
      if (sameColors) {
        borderPaths = new Path[] {whole};
        borderPaints = new Paint[] {sidePaint(first)};
        return;
      }
      ring = whole;
    }
    float[] outside = {outer.left, outer.top, outer.right, outer.top, outer.right, outer.bottom, outer.left, outer.bottom};
    float[] inside = {inner.left, inner.top, inner.right, inner.top, inner.right, inner.bottom, inner.left, inner.bottom};
    // two sides part along the line from the box's corner through its padding box's, and on past the curve there
    for (int corner = 0; corner < 4; corner++) {
      float x = inside[corner * 2] - outside[corner * 2], y = inside[corner * 2 + 1] - outside[corner * 2 + 1];
      if (innerCorners[corner * 2] == 0 || innerCorners[corner * 2 + 1] == 0 || (x == 0 && y == 0)) continue;
      float past = 1 / (Math.abs(x) / innerCorners[corner * 2] + Math.abs(y) / innerCorners[corner * 2 + 1]);
      inside[corner * 2] += x * past;
      inside[corner * 2 + 1] += y * past;
    }
    ArrayList<Path> paths = new ArrayList<>();
    ArrayList<Paint> paints = new ArrayList<>();
    for (int side = 0; side < 4; side++) {
      if (widths[side] <= 0 || Color.alpha(sideColor(side)) == 0) continue;
      int next = (side + 1) % 4;
      Path face = new Path();
      if (sameColors) {
        face.addRect(sideBox(side, outer, inner), Path.Direction.CW);
      } else {
        face.moveTo(outside[side * 2], outside[side * 2 + 1]);
        face.lineTo(outside[next * 2], outside[next * 2 + 1]);
        face.lineTo(inside[next * 2], inside[next * 2 + 1]);
        face.lineTo(inside[side * 2], inside[side * 2 + 1]);
        face.close();
      }
      paths.add(face);
      paints.add(sidePaint(side));
    }
    borderPaths = paths.toArray(new Path[0]);
    borderPaints = paints.toArray(new Paint[0]);
  }

  // sides of one color meet square, the upper and the lower one across the others, so no seam shows between them
  private static RectF sideBox(int side, RectF outer, RectF inner) {
    switch (side) {
      case 0: return new RectF(outer.left, outer.top, outer.right, inner.top);
      case 1: return new RectF(inner.right, inner.top, outer.right, inner.bottom);
      case 2: return new RectF(outer.left, inner.bottom, outer.right, outer.bottom);
      default: return new RectF(outer.left, inner.top, inner.left, inner.bottom);
    }
  }

  private Paint sidePaint(int side) {
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    paint.setColor(sideColor(side));
    return paint;
  }

  private int sideColor(int side) {
    int at = 4 + side * 4;
    return Color.argb((float) border[at + 3], (float) border[at], (float) border[at + 1], (float) border[at + 2]);
  }

  private static void strokeStyle(Paint paint, int style, float width) {
    paint.setStrokeWidth(width);
    paint.setStrokeCap(style == DOTTED ? Paint.Cap.ROUND : Paint.Cap.BUTT);
    paint.setPathEffect(style == DASHED ? new DashPathEffect(new float[] {3 * width, 3 * width}, 0)
        : style == DOTTED ? new DashPathEffect(new float[] {0, 2 * width}, 0) : null);
  }

  // a box shadow draws outside its box only, as css clips it there
  private void drawShadows(Canvas canvas) {
    Rect bounds = getBounds();
    int restore = canvas.save();
    if (radii == null) canvas.clipOutRect(bounds);
    else canvas.clipOutPath(shape);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    for (double[] shadow : shadows) {
      if (shadow[8] != 0) continue;
      float spread = (float) shadow[3] * density;
      float sigma = (float) shadow[2] * density;
      RectF box = new RectF(bounds);
      box.offset((float) shadow[0] * density, (float) shadow[1] * density);
      box.inset(-spread, -spread);
      paint.setColor(Color.argb((float) shadow[7], (float) shadow[4], (float) shadow[5], (float) shadow[6]));
      // skia turns a mask filter's radius into the sigma 0.57735 * radius + 0.5
      paint.setMaskFilter(sigma > 0.5f ? new BlurMaskFilter((sigma - 0.5f) / 0.57735f, BlurMaskFilter.Blur.NORMAL) : null);
      float[] corners = new float[8];
      if (radii != null) for (int corner = 0; corner < 4; corner++)
        corners[corner * 2] = corners[corner * 2 + 1] = radii[corner] == 0 ? 0 : Math.max(0, radii[corner] + spread);
      Path path = new Path();
      path.addRoundRect(box, corners, Path.Direction.CW);
      canvas.drawPath(path, paint);
    }
    canvas.restoreToCount(restore);
  }

  // an inset shadow draws inside the padding box, around its box moved by the offset and
  // shrunk by the spread, over the background and under the border
  private void drawInsetShadows(Canvas canvas) {
    if (paddingBox.isEmpty()) return;
    Path padding = new Path();
    padding.addRoundRect(paddingBox, paddingCorners, Path.Direction.CW);
    int restore = canvas.save();
    canvas.clipPath(padding);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    for (double[] shadow : shadows) {
      if (shadow[8] == 0) continue;
      float x = (float) shadow[0] * density, y = (float) shadow[1] * density;
      float spread = (float) shadow[3] * density;
      float sigma = (float) shadow[2] * density;
      RectF hole = new RectF(paddingBox);
      hole.offset(x, y);
      hole.inset(spread, spread);
      float[] corners = new float[8];
      for (int index = 0; index < 8; index++)
        corners[index] = paddingCorners[index] == 0 ? 0 : Math.max(0, paddingCorners[index] - spread);
      // the ring reaches past the padding box by the offset, spread and blur, so its edge never shows
      RectF reach = new RectF(paddingBox);
      float past = Math.abs(x) + Math.abs(y) + Math.abs(spread) + 3 * sigma + 1;
      reach.inset(-past, -past);
      Path ring = new Path();
      ring.setFillType(Path.FillType.EVEN_ODD);
      ring.addRect(reach, Path.Direction.CW);
      if (hole.width() > 0 && hole.height() > 0) ring.addRoundRect(hole, corners, Path.Direction.CW);
      paint.setColor(Color.argb((float) shadow[7], (float) shadow[4], (float) shadow[5], (float) shadow[6]));
      paint.setMaskFilter(sigma > 0.5f ? new BlurMaskFilter((sigma - 0.5f) / 0.57735f, BlurMaskFilter.Blur.NORMAL) : null);
      canvas.drawPath(ring, paint);
    }
    canvas.restoreToCount(restore);
  }

  @Override public void draw(Canvas canvas) {
    updateShape();
    if (!shadows.isEmpty()) drawShadows(canvas);
    drawFill(canvas);
    if (!shadows.isEmpty()) drawInsetShadows(canvas);
    if (borderPaths != null) drawBorder(canvas);
    if (outlinePaint == null) return;
    float halfStroke = outlinePaint.getStrokeWidth() / 2;
    drawOutline(canvas, outlineOffset + halfStroke);
    if (outlinePaint.getStrokeWidth() < outlineWidth)
      drawOutline(canvas, outlineOffset + outlineWidth - halfStroke);
  }

  // the color and the layers over it, inside the corners
  private void drawFill(Canvas canvas) {
    boolean colored = Color.alpha(fill.getColor()) != 0;
    if (tiles.isEmpty()) {
      if (!colored) return;
      if (radii == null) canvas.drawRect(getBounds(), fill);
      else canvas.drawPath(shape, fill);
      return;
    }
    int restore = canvas.save();
    if (radii != null) canvas.clipPath(shape);
    if (colored) canvas.drawRect(getBounds(), fill);
    for (TileLayer tile : tiles) tile.draw(canvas);
    canvas.restoreToCount(restore);
  }

  private void drawBorder(Canvas canvas) {
    for (int index = 0; index < borderPaths.length; index++) {
      if (ring == null) {
        canvas.drawPath(borderPaths[index], borderPaints[index]);
        continue;
      }
      int restore = canvas.save();
      canvas.clipPath(borderPaths[index]);
      canvas.drawPath(ring, borderPaints[index]);
      canvas.restoreToCount(restore);
    }
  }

  private void drawOutline(Canvas canvas, float outset) {
    RectF contour = new RectF(getBounds());
    contour.inset(-outset, -outset);
    if (contour.isEmpty()) return;
    if (radii == null) {
      canvas.drawRect(contour, outlinePaint);
      return;
    }
    float[] corners = new float[8];
    for (int corner = 0; corner < 4; corner++) {
      float radius = radii[corner] == 0 ? 0 : Math.max(0, radii[corner] + outset);
      corners[corner * 2] = corners[corner * 2 + 1] = radius;
    }
    Path outline = new Path();
    outline.addRoundRect(contour, corners, Path.Direction.CW);
    canvas.drawPath(outline, outlinePaint);
  }

  @Override public void getOutline(Outline outline) {
    if (radii == null) outline.setRect(getBounds());
    else if (radii[0] == radii[1] && radii[0] == radii[2] && radii[0] == radii[3])
      outline.setRoundRect(getBounds(), radii[0]);
    else {
      updateShape();
      outline.setConvexPath(shape);
    }
  }

  // a box fades through its view, and nothing tints it
  @Override public void setAlpha(int alpha) {}
  @Override public void setColorFilter(ColorFilter filter) {}
  @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
