package android.net;

import java.io.File;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** A link: to a website, to a file, or to something in a folder the user chose. */
public final class Uri {
    private final String s;
    private Uri(String s) { this.s = s; }
    public static final Uri EMPTY = new Uri("");
    public static Uri parse(String s) { return new Uri(s); }
    public static Uri fromFile(File f) { return new Uri(f.toURI().toString().replaceFirst("^file:/+", "file:///")); }
    @Override public String toString() { return s; }
    @Override public boolean equals(Object o) { return o instanceof Uri u && u.s.equals(s); }
    @Override public int hashCode() { return s.hashCode(); }
    public String getScheme() { int i = s.indexOf(':'); return i <= 0 ? null : s.substring(0, i); }
    private String rest() { int i = s.indexOf("://"); return i < 0 ? s : s.substring(i + 3); }
    public String getAuthority() { if (!s.contains("://")) return null; String r = rest(); int i = 0; while (i < r.length() && "/?#".indexOf(r.charAt(i)) < 0) i++; return r.substring(0, i); }
    public String getHost() { String a = getAuthority(); if (a == null) return null; a = a.substring(a.lastIndexOf('@') + 1); int i = a.startsWith("[") ? a.indexOf(']') + 1 : a.indexOf(':'); return i > 0 ? a.substring(0, i) : a; }
    private String rawPath() { String r = rest(); int i = r.indexOf('/'); if (i < 0) return ""; int e = i; while (e < r.length() && "?#".indexOf(r.charAt(e)) < 0) e++; return r.substring(i, e); }
    public String getPath() { return decode(rawPath()); }
    public List<String> getPathSegments() { List<String> l = new ArrayList<>(); for (String p : rawPath().split("/")) if (!p.isEmpty()) l.add(decode(p)); return l; }
    public String getLastPathSegment() { List<String> l = getPathSegments(); return l.isEmpty() ? null : l.get(l.size() - 1); }
    public String getQueryParameter(String k) { int q = s.indexOf('?'); if (q < 0) return null; for (String p : s.substring(q + 1).split("#")[0].split("&")) { int e = p.indexOf('='); if (decode(e < 0 ? p : p.substring(0, e)).equals(k)) return e < 0 ? "" : decode(p.substring(e + 1).replace('+', ' ')); } return null; }
    public static String encode(String t) { return encode(t, null); }
    public static String encode(String t, String keep) { if (t == null) return null; StringBuilder b = new StringBuilder(); for (byte x : t.getBytes(StandardCharsets.UTF_8)) { char c = (char) (x & 0xFF); if (c < 128 && (Character.isLetterOrDigit(c) || "_-!.~'()*".indexOf(c) >= 0 || keep != null && keep.indexOf(c) >= 0)) b.append(c); else b.append(String.format("%%%02X", x & 0xFF)); } return b.toString(); }
    public static String decode(String t) { try { return URLDecoder.decode(t.replace("+", "%2B"), StandardCharsets.UTF_8); } catch (IllegalArgumentException e) { return t; } }
    /** The file on this computer it stands for, or null. */
    public File toFile() {
        String k = getScheme();
        if ("file".equals(k)) { try { return new File(URI.create(s.replaceFirst("^file:/*", "file:/"))); } catch (Exception e) { String p = getPath(); return new File(p.matches("^/[A-Za-z]:.*") ? p.substring(1) : p); } }
        if ("content".equals(k) && "files".equals(getAuthority())) { List<String> l = getPathSegments(); int i = l.indexOf("document"); if (i < 0) i = l.indexOf("tree"); return i < 0 || i + 1 >= l.size() ? null : android.provider.DocumentsContract.fileOf(l.get(i + 1)); }
        return null;
    }
}
