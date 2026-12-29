package android.os;

public class SystemClock { private static final long START = System.nanoTime() - 3_600_000_000_000L; public static long elapsedRealtime() { return (System.nanoTime() - START) / 1_000_000; } public static long uptimeMillis() { return elapsedRealtime(); } public static long elapsedRealtimeNanos() { return System.nanoTime() - START; } }
