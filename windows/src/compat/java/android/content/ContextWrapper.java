package android.content;

import android.content.res.*;
import java.io.File;

public class ContextWrapper extends Context {
    protected Context base;
    public ContextWrapper(Context base) { this.base = base; }
    public Context getBaseContext() { return base; }
    @Override public Context getApplicationContext() { return base.getApplicationContext(); }
    @Override public File getFilesDir() { return base.getFilesDir(); }
    @Override public File getCacheDir() { return base.getCacheDir(); }
    @Override public File getExternalFilesDir(String type) { return base.getExternalFilesDir(type); }
    @Override public SharedPreferences getSharedPreferences(String name, int mode) { return base.getSharedPreferences(name, mode); }
    @Override public AssetManager getAssets() { return base.getAssets(); }
    @Override public Resources getResources() { return base.getResources(); }
    @Override public ContentResolver getContentResolver() { return base.getContentResolver(); }
    @Override public android.content.pm.PackageManager getPackageManager() { return base.getPackageManager(); }
    @Override public Object getSystemService(String name) { return base.getSystemService(name); }
    @Override public <T> T getSystemService(Class<T> kind) { return base.getSystemService(kind); }
    @Override public void startActivity(Intent intent) { base.startActivity(intent); }
    @Override public Context createConfigurationContext(Configuration c) { return base.createConfigurationContext(c); }
}
