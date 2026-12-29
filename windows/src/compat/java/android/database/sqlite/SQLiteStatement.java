package android.database.sqlite;

import java.sql.*;

public class SQLiteStatement implements java.io.Closeable {
    private final PreparedStatement s; private final SQLiteDatabase d; SQLiteStatement(SQLiteDatabase d, PreparedStatement s) { this.d = d; this.s = s; }
    public void bindString(int i, String v) { SQLiteDatabase.run(() -> s.setString(i, v)); } public void bindLong(int i, long v) { SQLiteDatabase.run(() -> s.setLong(i, v)); } public void bindNull(int i) { SQLiteDatabase.run(() -> s.setNull(i, Types.NULL)); } public void bindDouble(int i, double v) { SQLiteDatabase.run(() -> s.setDouble(i, v)); }
    public long executeInsert() { d.writing(() -> SQLiteDatabase.run(s::executeUpdate)); return 1; }
    public int executeUpdateDelete() { int[] n = { 0 }; d.writing(() -> SQLiteDatabase.run(() -> n[0] = s.executeUpdate())); return n[0]; }
    public void clearBindings() { SQLiteDatabase.run(s::clearParameters); }
    @Override public void close() { SQLiteDatabase.run(s::close); }
}
