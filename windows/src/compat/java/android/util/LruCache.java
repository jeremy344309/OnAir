package android.util;

import java.util.*;

public class LruCache<K, V> { private final int most; private final LinkedHashMap<K, V> m = new LinkedHashMap<>(16, .75f, true); public LruCache(int most) { this.most = most; }
    public synchronized V get(K k) { return m.get(k); }
    public synchronized V put(K k, V v) { V old = m.put(k, v); while (m.size() > most) { Iterator<K> i = m.keySet().iterator(); i.next(); i.remove(); } return old; }
    public synchronized V remove(K k) { return m.remove(k); } public synchronized void evictAll() { m.clear(); } public synchronized int size() { return m.size(); } }
