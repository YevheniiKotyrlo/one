package android.view;

public class View {
  public static final int VISIBLE = 0, INVISIBLE = 4;

  ViewGroup parent;
  private int visibility = VISIBLE;

  public final ViewGroup getParent() { return parent; }
  public int getVisibility() { return visibility; }
  public void setVisibility(int next) { visibility = next; }
  public boolean canScrollVertically(int direction) { return false; }
}
