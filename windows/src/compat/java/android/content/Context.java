package android.content;

import android.content.res.*;
import java.io.File;

/**
 * Stand-ins for the small part of Android that the shared code asks for. They exist so that the very
 * same sources make the phone's app and the computer's; each does on a computer what its name says.
 */
public abstract class Context {
    public static final int MODE_PRIVATE = 0;
    public static final String AUDIO_SERVICE = "audio", UI_MODE_SERVICE = "uimode", CONNECTIVITY_SERVICE = "connectivity", POWER_SERVICE = "power";
    public abstract Context getApplicationContext();
    public abstract File getFilesDir();
    public abstract File getCacheDir();
    public File getNoBackupFilesDir() { File f = new File(getFilesDir().getParentFile(), "local"); f.mkdirs(); return f; }
    public abstract File getExternalFilesDir(String type);
    public abstract SharedPreferences getSharedPreferences(String name, int mode);
    public abstract AssetManager getAssets();
    public abstract Resources getResources();
    public abstract ContentResolver getContentResolver();
    public abstract android.content.pm.PackageManager getPackageManager();
    public abstract Object getSystemService(String name);
    public abstract <T> T getSystemService(Class<T> kind);
    public abstract void startActivity(Intent intent);
    public abstract Context createConfigurationContext(Configuration c);
    public String getPackageName() { return "com.israeliradio.app"; }
    public File getDatabasePath(String name) { if (new File(name).isAbsolute()) return new File(name); File d = new File(getFilesDir().getParentFile(), "databases"); d.mkdirs(); return new File(d, name); }
    public final String getString(int id) { return getResources().getString(id); }
    public final String getString(int id, Object... args) { return getResources().getString(id, args); }
    public final CharSequence getText(int id) { return getResources().getString(id); }
}
