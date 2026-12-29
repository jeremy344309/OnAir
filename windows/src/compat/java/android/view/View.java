package android.view;

public class View { public static final int IMPORTANT_FOR_ACCESSIBILITY_NO = 2; private boolean on; public boolean getKeepScreenOn() { return on; } public void setKeepScreenOn(boolean v) { on = v; com.israeliradio.app.win.Windows.INSTANCE.awake("page" + System.identityHashCode(this), v, Long.MAX_VALUE / 4, true); } public Object getParent() { return null; } }
