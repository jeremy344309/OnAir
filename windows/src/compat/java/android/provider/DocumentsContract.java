package android.provider;

import android.net.Uri;
import java.io.File;

/** Files and folders the user chose, written the way Android writes them: "C:Music/Album/01.mp3". */
public class DocumentsContract {
    public static final String AUTHORITY = "files";
    public static class Document { public static final String COLUMN_DOCUMENT_ID = "document_id", COLUMN_DISPLAY_NAME = "_display_name", COLUMN_MIME_TYPE = "mime_type", COLUMN_SIZE = "_size", COLUMN_LAST_MODIFIED = "last_modified", MIME_TYPE_DIR = "vnd.android.document/directory"; }
    public static String idOf(File f) { String p = f.getAbsolutePath().replace('\\', '/'); int c = p.indexOf(":/"); if (c == 1) return p.substring(0, 2) + p.substring(3); return p.startsWith("//") ? "net:" + p.substring(2) : "root:" + p.replaceFirst("^/", ""); }
    public static File fileOf(String id) { int c = id.indexOf(':'); if (c < 0) return new File(id); String v = id.substring(0, c), p = id.substring(c + 1); return v.equals("root") ? new File("/" + p) : v.equals("net") ? new File("\\\\" + p.replace('/', '\\')) : new File(v + ":/" + p); }
    private static String after(Uri u, String mark) { java.util.List<String> s = u.getPathSegments(); int i = s.indexOf(mark); if (i < 0 || i + 1 >= s.size()) throw new IllegalArgumentException("not such a link"); return s.get(i + 1); }
    public static String getTreeDocumentId(Uri u) { return after(u, "tree"); }
    public static String getDocumentId(Uri u) { return after(u, "document"); }
    public static Uri buildTreeDocumentUri(String authority, String id) { return Uri.parse("content://" + AUTHORITY + "/tree/" + Uri.encode(id)); }
    public static Uri buildDocumentUriUsingTree(Uri tree, String id) { return Uri.parse("content://" + AUTHORITY + "/tree/" + Uri.encode(getTreeDocumentId(tree)) + "/document/" + Uri.encode(id)); }
    public static Uri buildChildDocumentsUriUsingTree(Uri tree, String id) { return Uri.parse(buildDocumentUriUsingTree(tree, id) + "/children"); }
    public static Uri treeOf(File f) { return buildTreeDocumentUri(AUTHORITY, idOf(f)); }
    public static String mime(String name) {
        String e = name.substring(name.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT);
        return switch (e) { case "mp3" -> "audio/mpeg"; case "m4a", "m4b" -> "audio/mp4"; case "aac" -> "audio/aac"; case "flac" -> "audio/flac"; case "ogg", "oga" -> "audio/ogg"; case "opus" -> "audio/opus"; case "wav" -> "audio/x-wav"; case "wma" -> "audio/x-ms-wma"; case "aif", "aiff" -> "audio/x-aiff"; case "mka" -> "audio/x-matroska";
            case "mp4", "m4v" -> "video/mp4"; case "mkv" -> "video/x-matroska"; case "webm" -> "video/webm"; case "mov" -> "video/quicktime"; case "avi" -> "video/x-msvideo"; default -> null; };
    }
}
