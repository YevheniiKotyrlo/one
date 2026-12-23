package dev.peach.core;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.os.Build;
import android.view.TextureView;
import android.view.View;

public class FrameRateCheck {
  public static void main(String[] args) {
    // a view can ask for a frame rate from 35 on
    for (int sdk : new int[] {31, 34, 35, 36}) {
      Build.VERSION.SDK_INT = sdk;
      float high = sdk >= 35 ? View.REQUESTED_FRAME_RATE_CATEGORY_HIGH : View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT;
      PeachTextureView view = view();
      for (int frame = 0; frame < 3; frame++) {
        view.frameQueued(true);
        expect("a frame of an animation", sdk, high, view);
      }
      view.frameQueued(false);
      expect("a lone frame", sdk, View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT, view);
    }
    System.out.println("a PeachTextureView asks for the high frame rate while its app draws at every vsync");
  }

  private static PeachTextureView view() {
    PeachTextureView view = new PeachTextureView(new Context());
    view.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
      @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {}
      @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {}
      @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) { return true; }
      @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}
    });
    view.attach(300, 200);
    return view;
  }

  // the window draws the view, and the rate it asks for then is the one that counts
  private static void expect(String what, int sdk, float rate, PeachTextureView view) {
    float voted = view.traverse();
    if (Float.compare(voted, rate) != 0)
      throw new AssertionError(what + " on API " + sdk + " asks for " + voted + ", expected " + rate);
  }
}
