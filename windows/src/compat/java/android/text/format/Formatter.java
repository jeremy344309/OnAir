package android.text.format;

public class Formatter { public static String formatShortFileSize(android.content.Context c, long n) { return formatFileSize(c, n); } public static String formatFileSize(android.content.Context c, long n) { if (n < 1000) return n + " B"; double v = n; String[] u = { "kB", "MB", "GB", "TB" }; int i = -1; while (v >= 1000 && i < 3) { v /= 1000; i++; } return String.format(java.util.Locale.ROOT, v < 10 ? "%.1f %s" : "%.0f %s", v, u[i]); } }
