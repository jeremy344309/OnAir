package android.content;

import android.net.Uri;
import java.util.*;

public class Intent {
    public static final String ACTION_VIEW = "view", ACTION_SEND = "send", EXTRA_TEXT = "text", EXTRA_STREAM = "stream", EXTRA_SUBJECT = "subject", EXTRA_INTENT = "intent";
    public static final int FLAG_ACTIVITY_NEW_TASK = 1, FLAG_GRANT_READ_URI_PERMISSION = 2;
    private final String action; private Uri data; private String type; private int flags; public final Map<String, Object> extras = new HashMap<>();
    public Intent(String action) { this.action = action; } public Intent(String action, Uri data) { this.action = action; this.data = data; }
    public String getAction() { return action; } public Uri getData() { return data; } public String getType() { return type; }
    public Intent setType(String t) { type = t; return this; } public Intent setData(Uri u) { data = u; return this; }
    public Intent putExtra(String k, String v) { extras.put(k, v); return this; } public Intent putExtra(String k, Uri v) { extras.put(k, v); return this; }
    public Intent addFlags(int f) { flags |= f; return this; } public Intent setPackage(String p) { return this; }
    public static Intent createChooser(Intent what, CharSequence title) { return what; }
}
