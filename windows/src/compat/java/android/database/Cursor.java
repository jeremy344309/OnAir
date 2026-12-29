package android.database;

import java.util.*;

/** Rows, one after another. */
public class Cursor implements java.io.Closeable {
    public interface Source { Object[] next(); void close(); }
    private final Iterator<Object[]> rows; private final Runnable end; private final String[] cols; private Object[] row; private boolean begun = false;
    public Cursor(String[] cols, Iterator<Object[]> rows, Runnable end) { this.cols = cols; this.rows = rows; this.end = end; }
    public boolean moveToNext() { begun = true; row = rows.hasNext() ? rows.next() : null; return row != null; }
    public boolean moveToFirst() { if (!begun) { begun = true; row = rows.hasNext() ? rows.next() : null; } return row != null; }
    public boolean isNull(int i) { return row[i] == null; }
    public String getString(int i) { Object o = row[i]; return o == null ? null : o.toString(); }
    public long getLong(int i) { Object o = row[i]; return o == null ? 0 : o instanceof Number n ? n.longValue() : Long.parseLong(o.toString()); }
    public int getInt(int i) { return (int) getLong(i); } public double getDouble(int i) { Object o = row[i]; return o == null ? 0 : ((Number) o).doubleValue(); }
    public int getColumnIndexOrThrow(String n) { for (int i = 0; i < cols.length; i++) if (cols[i].equals(n)) return i; throw new IllegalArgumentException(n); }
    @Override public void close() { if (end != null) end.run(); }
}
