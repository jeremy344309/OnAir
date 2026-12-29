package android.content;

import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import java.io.*;
import java.util.*;

/** Opens files and lists the folders the user chose. */
public class ContentResolver {
    public static final String QUERY_ARG_SQL_SELECTION = "sel", QUERY_ARG_SQL_SELECTION_ARGS = "args";
    public static class UriPermission { private final Uri u; UriPermission(Uri u) { this.u = u; } public Uri getUri() { return u; } public boolean isReadPermission() { File f = u.toFile(); return f != null && f.canRead(); } }
    public InputStream openInputStream(Uri u) throws FileNotFoundException { File f = u.toFile(); if (f == null) throw new FileNotFoundException("not a file"); return new FileInputStream(f); }
    public OutputStream openOutputStream(Uri u) throws FileNotFoundException { return openOutputStream(u, "w"); }
    public OutputStream openOutputStream(Uri u, String mode) throws FileNotFoundException { File f = u.toFile(); if (f == null) throw new FileNotFoundException("not a file"); return new FileOutputStream(f, mode.contains("a")); }
    public ParcelFileDescriptor openFileDescriptor(Uri u, String mode) throws FileNotFoundException { File f = u.toFile(); if (f == null || !f.canRead()) throw new FileNotFoundException("not readable"); return new ParcelFileDescriptor(f); }
    public void takePersistableUriPermission(Uri u, int flags) {}
    public void releasePersistableUriPermission(Uri u, int flags) {}
    /** (On a computer every folder can be read that the user may read.) */
    public List<UriPermission> getPersistedUriPermissions() { return new AbstractList<UriPermission>() { public UriPermission get(int i) { throw new IndexOutOfBoundsException(); } public int size() { return 0; } }; }
    public Uri insert(Uri u, ContentValues v) { return null; }
    public int update(Uri u, ContentValues v, String w, String[] a) { return 0; }
    public int delete(Uri u, String w, String[] a) { File f = u.toFile(); return f != null && f.delete() ? 1 : 0; }
    public Cursor query(Uri u, String[] cols, android.os.Bundle args, Object cancel) { return null; }
    public Cursor query(Uri u, String[] cols, String sel, String[] args, String order) {
        File f = u.toFile(); if (f == null) return null; List<File> all = new ArrayList<>();
        if (u.toString().endsWith("/children")) { File[] l = f.listFiles(); if (l == null) throw new SecurityException("folder not readable"); Arrays.sort(l, (a, b) -> a.getName().compareToIgnoreCase(b.getName())); for (File x : l) if (!x.isHidden()) all.add(x); } else all.add(f);
        List<Object[]> rows = new ArrayList<>();
        for (File x : all) { Object[] r = new Object[cols.length]; for (int i = 0; i < cols.length; i++) r[i] = switch (cols[i]) {
            case DocumentsContract.Document.COLUMN_DOCUMENT_ID -> DocumentsContract.idOf(x);
            case DocumentsContract.Document.COLUMN_DISPLAY_NAME -> x.getName();
            case DocumentsContract.Document.COLUMN_MIME_TYPE -> x.isDirectory() ? DocumentsContract.Document.MIME_TYPE_DIR : DocumentsContract.mime(x.getName());
            case DocumentsContract.Document.COLUMN_SIZE -> x.length();
            case DocumentsContract.Document.COLUMN_LAST_MODIFIED -> x.lastModified();
            default -> null; }; rows.add(r); }
        return new Cursor(cols, rows.iterator(), null);
    }
}
