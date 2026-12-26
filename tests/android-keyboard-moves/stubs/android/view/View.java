package android.view;

import android.content.res.Resources;

public class View {
  public View findFocus() { return null; }

  public Resources getResources() { return new Resources(); }

  public AttachedSurfaceControl getRootSurfaceControl() { return null; }

  public ViewTreeObserver getViewTreeObserver() { return new ViewTreeObserver(); }
}
