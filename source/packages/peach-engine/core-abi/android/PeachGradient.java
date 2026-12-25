package dev.peach.core;

import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;

// a css gradient as the core's paint has it: two points in parts of its tile, its stops, then its shape
final class PeachGradient {
  private static final int RADIAL = 1;
  private static final int CONIC = 2;

  // where the paint goes on after it
  final int end;
  private final double[] values;
  private final int offset, shape;
  private final int[] colors;
  private final float[] positions;

  PeachGradient(double[] values, int offset, boolean shaped) {
    this.values = values;
    this.offset = offset;
    int count = (int) values[offset + 4];
    colors = new int[count];
    positions = new float[count];
    int stopOffset = offset + 5;
    for (int stop = 0; stop < count; stop++, stopOffset += 5) {
      positions[stop] = (float) values[stopOffset];
      colors[stop] = Color.argb((float) values[stopOffset + 4], (float) values[stopOffset + 1],
          (float) values[stopOffset + 2], (float) values[stopOffset + 3]);
    }
    shape = shaped ? (int) values[stopOffset++] : 0;
    end = stopOffset;
  }

  // the color that fills a tile without a shader
  int color() { return colors[colors.length - 1]; }

  // null where one color fills the tile. a radial gradient's second point is the center plus both radii;
  // a conic one's points along the angle where the sweep starts
  Shader shader(float x, float y, float width, float height) {
    float x0 = x + width * (float) values[offset];
    float y0 = y + height * (float) values[offset + 1];
    float x1 = x + width * (float) values[offset + 2];
    float y1 = y + height * (float) values[offset + 3];
    if (colors.length == 1 || (x0 == x1 && y0 == y1)) return null;
    if (shape != RADIAL && shape != CONIC)
      return new LinearGradient(x0, y0, x1, y1, colors, positions, Shader.TileMode.CLAMP);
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
}
