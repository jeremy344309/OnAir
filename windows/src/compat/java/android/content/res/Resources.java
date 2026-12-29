package android.content.res;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** The app's words and drawings, read from what the build made of the phone app's resources. */
public class Resources {
    private static final Map<String, Map<Integer, String>> TEXT = new HashMap<>(); private static final Map<Integer, String> FILES = new HashMap<>(); private static final Map<String, Integer> NAMES = new HashMap<>(); private static final Map<Integer, String> BY_ID = new HashMap<>();
    static { TEXT.put("en", read("/res/strings_en.tsv")); TEXT.put("iw", read("/res/strings_iw.tsv")); for (Map.Entry<Integer, String> e : read("/res/files.tsv").entrySet()) { String[] p = e.getValue().split("\t"); NAMES.put(p[0], e.getKey()); BY_ID.put(e.getKey(), p[0]); FILES.put(e.getKey(), p[1]); } }
    private static Map<Integer, String> read(String f) {
        Map<Integer, String> m = new HashMap<>(4096); InputStream in = Resources.class.getResourceAsStream(f); if (in == null) return m;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) { String l; while ((l = r.readLine()) != null) { int t = l.indexOf('\t'); if (t > 0) m.put(Integer.parseInt(l.substring(0, t)), l.substring(t + 1).replace("\\n", "\n")); } } catch (IOException e) { throw new UncheckedIOException(e); }
        return m;
    }
    private static volatile Resources system; public static Resources getSystem() { if (system == null) system = new Resources(new Configuration()); return system; }
    private final Configuration c; public Resources(Configuration c) { this.c = c; }
    public Configuration getConfiguration() { return c; }
    private Locale locale() { return c.getLocales().get(0); }
    private boolean hebrew() { String l = locale().getLanguage(); return l.equals("iw") || l.equals("he"); }
    private String text(int id) { String t = hebrew() ? TEXT.get("iw").get(id) : null; if (t == null) t = TEXT.get("en").get(id); if (t == null) throw new NotFoundException("text " + id); return t; }
    public static class NotFoundException extends RuntimeException { public NotFoundException(String m) { super(m); } }
    public String getString(int id) { return text(id); }
    public String getString(int id, Object... args) { return String.format(locale(), text(id), args); }
    /** (Written one after another: one, two, other.) */
    public String getQuantityString(int id, int n, Object... args) { String[] p = text(id).split("\u0001", -1); String t = n == 1 && !p[0].isEmpty() ? p[0] : n == 2 && hebrew() && !p[1].isEmpty() ? p[1] : p[2]; return args.length == 0 ? t : String.format(locale(), t, args); }
    public String getQuantityString(int id, int n) { return getQuantityString(id, n, new Object[0]); }
    public int getIdentifier(String name, String type, String pkg) { Integer i = NAMES.get(type + "/" + name); return i == null ? 0 : i; }
    public String getResourceEntryName(int id) { String n = BY_ID.get(id); return n == null ? "?" : n.substring(n.indexOf('/') + 1); }
    /** The file of a drawing or a typeface. */
    public static byte[] bytes(int id) { String f = FILES.get(id); if (f == null) throw new NotFoundException("file " + id); try (InputStream s = Resources.class.getResourceAsStream("/res/" + f)) { return s.readAllBytes(); } catch (IOException e) { throw new UncheckedIOException(e); } }
    public static String fileName(int id) { return FILES.get(id); }
}
