package android.os;

/** Set by the app: the laptop runs on its battery with saving on, or the computer is about to sleep. */
public class PowerManager { public static volatile boolean saving = false; public boolean isPowerSaveMode() { return saving; } public boolean isInteractive() { return true; } }
