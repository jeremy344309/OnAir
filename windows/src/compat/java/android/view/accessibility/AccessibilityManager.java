package android.view.accessibility;

public class AccessibilityManager { public static final int FLAG_CONTENT_TEXT = 2, FLAG_CONTENT_CONTROLS = 4; public interface TouchExplorationStateChangeListener { void onTouchExplorationStateChanged(boolean on); }
    public boolean isTouchExplorationEnabled() { return com.israeliradio.app.win.WinCom.INSTANCE.getReader(); } public boolean isEnabled() { return com.israeliradio.app.win.WinCom.INSTANCE.getReader(); } public int getRecommendedTimeoutMillis(int ms, int flags) { return ms; }
    public boolean addTouchExplorationStateChangeListener(TouchExplorationStateChangeListener l) { return true; } public boolean removeTouchExplorationStateChangeListener(TouchExplorationStateChangeListener l) { return true; } }
