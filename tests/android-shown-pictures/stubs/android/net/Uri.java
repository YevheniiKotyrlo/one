package android.net;

import java.io.File;

public final class Uri {
  private Uri() {}

  public static Uri fromFile(File file) { return new Uri(); }
  public static Uri parse(String address) { return new Uri(); }
  public static String decode(String text) { return text; }
  public String getScheme() { return "file"; }
}
