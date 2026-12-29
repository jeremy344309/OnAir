package android.app;

import android.content.*;

/** A computer has no activities: only its name is needed. */
public class Activity extends ContextWrapper {
    public Activity(Context base) { super(base); }
    public boolean isChangingConfigurations() { return false; }
    public int requestedOrientation = -1;
    public android.view.Window getWindow() { return null; }
}
