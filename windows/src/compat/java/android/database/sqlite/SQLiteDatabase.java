package android.database.sqlite;

import android.content.ContentValues;
import android.database.Cursor;
import java.io.File;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;

/** SQLite as the shared code knows it. One connection writes; others read meanwhile, so a guide being taken in doesn't hold up the screen. */
public class SQLiteDatabase implements java.io.Closeable {
    public static final int CONFLICT_REPLACE = 5, CONFLICT_IGNORE = 4;
    interface Work { void go() throws SQLException; }
    static void run(Work w) { try { w.go(); } catch (SQLException e) { throw new android.database.SQLException(e.getMessage(), e); } }
    private final File file; private final Connection write; private final ReentrantLock lock = new ReentrantLock(true); private final BlockingDeque<Connection> free = new LinkedBlockingDeque<>(); private final java.util.concurrent.atomic.AtomicInteger made = new java.util.concurrent.atomic.AtomicInteger();
    private boolean good; private int deep; private volatile boolean closed = false;
    SQLiteDatabase(File f, boolean log) {
        file = f; write = open(); run(() -> { try (Statement s = write.createStatement()) { s.execute("PRAGMA journal_mode=WAL"); s.execute("PRAGMA synchronous=NORMAL"); } });
    }
    private Connection open() { try { Class.forName("org.sqlite.JDBC"); Connection c = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath()); try (Statement s = c.createStatement()) { s.execute("PRAGMA busy_timeout=8000"); } return c; } catch (Exception e) { throw new android.database.SQLException(String.valueOf(e.getMessage()), e); } }
    void writing(Runnable r) { lock.lock(); try { r.run(); } finally { lock.unlock(); } }
    public boolean enableWriteAheadLogging() { return true; }
    public int getVersion() { return (int) one("PRAGMA user_version"); }
    private long one(String q) { long[] v = { 0 }; writing(() -> run(() -> { try (Statement s = write.createStatement(); ResultSet r = s.executeQuery(q)) { if (r.next()) v[0] = r.getLong(1); } })); return v[0]; }
    public void setVersion(int v) { execSQL("PRAGMA user_version = " + v); }
    public void execSQL(String q) { writing(() -> run(() -> { try (Statement s = write.createStatement()) { s.execute(q); } })); }
    public void execSQL(String q, Object[] a) { writing(() -> run(() -> { try (PreparedStatement s = write.prepareStatement(q)) { fill(s, a); s.executeUpdate(); } })); }
    private static void fill(PreparedStatement s, Object[] a) throws SQLException { if (a != null) for (int i = 0; i < a.length; i++) s.setObject(i + 1, a[i]); }
    public SQLiteStatement compileStatement(String q) { SQLiteStatement[] o = { null }; writing(() -> run(() -> o[0] = new SQLiteStatement(this, write.prepareStatement(q)))); return o[0]; }
    public void beginTransaction() { lock.lock(); if (deep++ == 0) { good = false; try { run(() -> { try (Statement s = write.createStatement()) { s.execute("BEGIN IMMEDIATE"); } }); } catch (RuntimeException e) { deep--; lock.unlock(); throw e; } } }
    public void beginTransactionNonExclusive() { beginTransaction(); }
    public void setTransactionSuccessful() { good = true; }
    public void endTransaction() { try { if (--deep == 0) { boolean ok = good; run(() -> { try (Statement s = write.createStatement()) { s.execute(ok ? "COMMIT" : "ROLLBACK"); } }); } } finally { lock.unlock(); } }
    public boolean yieldIfContendedSafely() { return false; }
    public long insertWithOnConflict(String table, String none, ContentValues v, int how) {
        StringJoiner n = new StringJoiner(", "), q = new StringJoiner(", "); for (String k : v.map.keySet()) { n.add(k); q.add("?"); }
        execSQL("INSERT OR " + (how == CONFLICT_IGNORE ? "IGNORE" : "REPLACE") + " INTO " + table + "(" + n + ") VALUES(" + q + ")", v.map.values().toArray()); return 1;
    }
    public int update(String table, ContentValues v, String where, String[] a) { StringJoiner n = new StringJoiner(", "); List<Object> all = new ArrayList<>(); for (Map.Entry<String, Object> e : v.map.entrySet()) { n.add(e.getKey() + " = ?"); all.add(e.getValue()); } if (a != null) all.addAll(Arrays.asList(a)); execSQL("UPDATE " + table + " SET " + n + (where == null ? "" : " WHERE " + where), all.toArray()); return 1; }
    public int delete(String table, String where, String[] a) { execSQL("DELETE FROM " + table + (where == null ? "" : " WHERE " + where), a == null ? new Object[0] : a); return 1; }
    /** (Whoever writes reads over the same connection, and so sees what isn't finished yet.) */
    public Cursor rawQuery(String q, String[] a) {
        boolean mine = lock.isHeldByCurrentThread(); Connection c = mine ? write : borrow();
        Runnable back = mine ? () -> {} : () -> { if (closed) run(c::close); else free.addFirst(c); };
        try {
            PreparedStatement s = c.prepareStatement(q); if (a != null) for (int i = 0; i < a.length; i++) s.setString(i + 1, a[i]);
            ResultSet r = s.executeQuery(); int n = r.getMetaData().getColumnCount(); String[] cols = new String[n]; for (int i = 0; i < n; i++) cols[i] = r.getMetaData().getColumnLabel(i + 1);
            return new Cursor(cols, new Iterator<Object[]>() {
                private Boolean more;
                public boolean hasNext() { if (more == null) run(() -> more = r.next()); return more; }
                public Object[] next() { if (!hasNext()) throw new NoSuchElementException(); more = null; Object[] row = new Object[n]; run(() -> { for (int i = 0; i < n; i++) row[i] = r.getObject(i + 1); }); return row; }
            }, new Runnable() { private boolean done; public synchronized void run() { if (done) return; done = true; try { SQLiteDatabase.run(() -> { r.close(); s.close(); }); } finally { back.run(); } } });
        } catch (SQLException e) { back.run(); throw new android.database.SQLException(e.getMessage(), e); }
    }
    private Connection borrow() { Connection c = free.pollFirst(); if (c != null) return c; if (made.incrementAndGet() <= 6) { try { return open(); } catch (RuntimeException e) { made.decrementAndGet(); throw e; } } made.decrementAndGet(); try { c = free.pollFirst(20, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } if (c == null) throw new android.database.SQLException("the database is busy", null); return c; }
    @Override public void close() { closed = true; writing(() -> run(write::close)); Connection c; while ((c = free.pollFirst()) != null) { Connection x = c; run(x::close); } }
}
