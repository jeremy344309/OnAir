package android.provider;

import android.net.Uri;

/** (Only named by code for phones; a computer keeps recordings and reports in ordinary folders.) */
public class MediaStore {
    public static final String VOLUME_EXTERNAL_PRIMARY = "external", QUERY_ARG_MATCH_PENDING = "pending"; public static final int MATCH_ONLY = 3;
    public static Uri setIncludePending(Uri u) { return u; }
    public static class Audio { public static class Media { public static final String _ID = "_id", SIZE = "_size", RELATIVE_PATH = "relative_path", IS_PENDING = "is_pending", DISPLAY_NAME = "_display_name", MIME_TYPE = "mime_type", DATE_ADDED = "date_added", DURATION = "duration"; public static Uri getContentUri(String v) { return Uri.parse("content://media/audio"); } } }
    public static class Downloads { public static final String DISPLAY_NAME = "_display_name", MIME_TYPE = "mime_type"; public static final Uri EXTERNAL_CONTENT_URI = Uri.parse("content://media/downloads"); }
}
