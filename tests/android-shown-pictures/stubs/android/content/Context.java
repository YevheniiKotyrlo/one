package android.content;

import android.net.Uri;
import android.util.DisplayMetrics;
import java.io.IOException;
import java.io.InputStream;

/** A phone's screen, and no files. */
public class Context {
  public static final class Resources {
    private final DisplayMetrics metrics = new DisplayMetrics();
    public DisplayMetrics getDisplayMetrics() { return metrics; }
  }

  public static final class ContentResolver {
    public InputStream openInputStream(Uri uri) throws IOException { throw new IOException("no file"); }
  }

  private final Resources resources = new Resources();

  public Context getApplicationContext() { return this; }
  public Resources getResources() { return resources; }
  public ContentResolver getContentResolver() { return new ContentResolver(); }
}
