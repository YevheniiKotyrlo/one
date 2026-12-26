package org.json;

import java.util.Collections;
import java.util.Iterator;

/** An empty one. */
public final class JSONObject {
  public JSONObject() {}
  public JSONObject(String text) throws JSONException {}

  public int length() { return 0; }
  public Iterator<String> keys() { return Collections.emptyIterator(); }
  public String optString(String name) { return ""; }
}
