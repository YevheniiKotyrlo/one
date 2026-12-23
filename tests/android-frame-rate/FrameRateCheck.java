package dev.peach.core;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.os.Build;
import android.os.Handler;
import android.view.Display;
import android.view.TextureView;
import android.view.View;
import android.view.Window;

public class FrameRateCheck {
  private static final Display.Mode SLOW = new Display.Mode(1080, 2340, 60), FAST = new Display.Mode(1080, 2340, 120);
  private static final Display.Mode OTHER_SIZE = new Display.Mode(1440, 3120, 144);

  public static void main(String[] args) {
    viewsAskFromAndroid15();
    windowAsksWhileTheAppMoves();
    windowAsksAgainAfterRest();
    windowLeavesOtherRatesAlone();
    System.out.println("an app that draws at every vsync asks for its display's high rate, and for none once it rests");
  }

  // a view can ask for a frame rate from 35 on
  private static void viewsAskFromAndroid15() {
    for (int sdk : new int[] {31, 34, 35, 36}) {
      Build.VERSION.SDK_INT = sdk;
      float high = sdk >= 35 ? View.REQUESTED_FRAME_RATE_CATEGORY_HIGH : View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT;
      PeachTextureView view = view();
      for (int frame = 0; frame < 3; frame++) {
        view.frameQueued(true);
        expect("a frame of an animation on API " + sdk, high, view.traverse());
      }
      view.frameQueued(false);
      expect("a lone frame on API " + sdk, View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT, view.traverse());
    }
  }

  private static void windowAsksWhileTheAppMoves() {
    Window window = window(SLOW, FAST, OTHER_SIZE);
    PeachWindowRate rate = new PeachWindowRate(window);
    move(rate, 10_000);
    expect("a window whose app moves", 120, window.getAttributes().preferredRefreshRate);
    expect("the layouts of 10 s of motion", 1, window.layouts());
    Handler.runUntil(Handler.now + 900);
    expect("a window whose app moved within the last second", 120, window.getAttributes().preferredRefreshRate);
    Handler.runUntil(Handler.now + 200);
    expect("a window whose app rests", 0, window.getAttributes().preferredRefreshRate);
    expect("the layouts of a motion and its rest", 2, window.layouts());
    Handler.runUntil(Handler.now + 10_000);
    expect("the layouts of a rest", 2, window.layouts());
  }

  private static void windowAsksAgainAfterRest() {
    Window window = window(SLOW, FAST);
    PeachWindowRate rate = new PeachWindowRate(window);
    for (int motion = 0; motion < 5; motion++) {
      move(rate, 100);
      Handler.runUntil(Handler.now + 500);
    }
    expect("the layouts of motions half a second apart", 1, window.layouts());
    Handler.runUntil(Handler.now + 2_000);
    move(rate, 100);
    expect("a window whose app moves after a rest", 120, window.getAttributes().preferredRefreshRate);
    rate.close();
    Handler.runUntil(Handler.now + 10_000);
    expect("the layouts of a window no longer in use", 3, window.layouts());
  }

  private static void windowLeavesOtherRatesAlone() {
    Window slow = window(SLOW);
    move(new PeachWindowRate(slow), 100);
    expect("the layouts for a display with one rate", 0, slow.layouts());

    Window own = window(SLOW, FAST);
    own.getAttributes().preferredRefreshRate = 60;
    move(new PeachWindowRate(own), 100);
    Handler.runUntil(Handler.now + 10_000);
    expect("a window its app asks another rate with", 60, own.getAttributes().preferredRefreshRate);
  }

  private static void move(PeachWindowRate rate, long duration) {
    for (long end = Handler.now + duration; Handler.now < end; Handler.runUntil(Handler.now + 8)) rate.moved();
  }

  private static Window window(Display.Mode... modes) { return new Window(new Context(new Display(modes))); }

  private static PeachTextureView view() {
    PeachTextureView view = new PeachTextureView(new Context(new Display(SLOW)));
    view.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
      @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {}
      @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {}
      @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) { return true; }
      @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}
    });
    view.attach(300, 200);
    return view;
  }

  private static void expect(String what, float expected, float value) {
    if (Float.compare(value, expected) != 0) throw new AssertionError(what + ": " + value + ", expected " + expected);
  }
}
