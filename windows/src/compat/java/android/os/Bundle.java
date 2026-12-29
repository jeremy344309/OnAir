package android.os;

import java.util.*;

public class Bundle { private final Map<String, Object> m = new HashMap<>();
    public void putString(String k, String v) { m.put(k, v); } public void putInt(String k, int v) { m.put(k, v); } public void putBoolean(String k, boolean v) { m.put(k, v); } public void putStringArray(String k, String[] v) { m.put(k, v); }
    public String getString(String k) { return (String) m.get(k); } public boolean getBoolean(String k) { return Boolean.TRUE.equals(m.get(k)); } public String[] getStringArray(String k) { return (String[]) m.get(k); } }
