package android.util;

import java.util.Arrays;

public final class Base64 {
  public static final int DEFAULT = 0;

  private Base64() {}

  public static byte[] decode(byte[] letters, int from, int length, int flags) {
    return java.util.Base64.getMimeDecoder().decode(Arrays.copyOfRange(letters, from, from + length));
  }
}
