package android.database.sqlite;

import android.content.Context;
import java.io.File;

public abstract class SQLiteOpenHelper {
    private final File file; private final int version; private SQLiteDatabase db;
    public SQLiteOpenHelper(Context c, String name, Object factory, int version) { file = name == null ? null : c.getDatabasePath(name); this.version = version; }
    public void onConfigure(SQLiteDatabase d) {} public void onOpen(SQLiteDatabase d) {}
    public abstract void onCreate(SQLiteDatabase d);
    public abstract void onUpgrade(SQLiteDatabase d, int from, int to);
    public void onDowngrade(SQLiteDatabase d, int from, int to) { throw new IllegalStateException("made by a newer version"); }
    private boolean log = false; public void setWriteAheadLoggingEnabled(boolean on) { log = on; }
    public synchronized SQLiteDatabase getWritableDatabase() {
        if (db != null) return db; SQLiteDatabase d = new SQLiteDatabase(file, true); onConfigure(d);
        int v = d.getVersion(); if (v != version) { d.beginTransaction(); try { if (v == 0) onCreate(d); else if (v < version) onUpgrade(d, v, version); else onDowngrade(d, v, version); d.setVersion(version); d.setTransactionSuccessful(); } finally { d.endTransaction(); } }
        onOpen(d); return db = d;
    }
    public SQLiteDatabase getReadableDatabase() { return getWritableDatabase(); }
    public synchronized void close() { if (db != null) { db.close(); db = null; } }
}
