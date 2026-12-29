package android.content;

import java.util.*;

public class ContentValues {
    public final LinkedHashMap<String, Object> map = new LinkedHashMap<>();
    public void putNull(String k) { map.put(k, null); }
    public void put(String k, String v) { map.put(k, v); } public void put(String k, Long v) { map.put(k, v); } public void put(String k, Integer v) { map.put(k, v); }
    public void put(String k, Boolean v) { map.put(k, v == null ? null : v ? 1 : 0); } public void put(String k, Double v) { map.put(k, v); }
}
