package android.app;

import android.content.*;

public class Application extends ContextWrapper {
    public Application(Context base) { super(base); }
    @Override public Context getApplicationContext() { return this; }
    public void onCreate() {}
}
