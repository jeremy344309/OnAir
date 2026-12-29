package android.provider;

import android.content.ContentResolver;

public class Settings {
    public static final String ACTION_APP_NOTIFICATION_SETTINGS = "notifications", EXTRA_APP_PACKAGE = "app";
    /** Set by the window: Windows' own "show animations" is off. */
    public static volatile boolean still = false;
    public static class Global { public static final String ANIMATOR_DURATION_SCALE = "animator_duration_scale"; public static float getFloat(ContentResolver r, String k, float d) { return still ? 0f : d; } }
    public static class Secure { public static int getInt(ContentResolver r, String k) throws Exception { throw new Exception("not there"); } }
}
