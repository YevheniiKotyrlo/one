package android.util;

import java.util.LinkedHashMap;

public class LruCache<K, V> {
  private final LinkedHashMap<K, V> entries = new LinkedHashMap<>(16, .75f, true);
  private final int most;
  private int size;

  public LruCache(int most) { this.most = most; }

  protected int sizeOf(K key, V value) { return 1; }

  public final synchronized V get(K key) { return entries.get(key); }

  public final synchronized V put(K key, V value) {
    V before = entries.put(key, value);
    size += sizeOf(key, value) - (before == null ? 0 : sizeOf(key, before));
    while (size > most) {
      K oldest = entries.keySet().iterator().next();
      size -= sizeOf(oldest, entries.remove(oldest));
    }
    return before;
  }

  public final synchronized void evictAll() {
    entries.clear();
    size = 0;
  }
}
