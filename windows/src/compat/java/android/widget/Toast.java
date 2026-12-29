package android.widget;

import android.content.Context;

/** A short message; the window shows it. */
public class Toast { public static final int LENGTH_LONG = 1, LENGTH_SHORT = 0; public static volatile java.util.function.Consumer<String> shower = t -> {}; private final CharSequence t; private Toast(CharSequence t) { this.t = t; }
    public static Toast makeText(Context c, CharSequence t, int len) { return new Toast(t); } public static Toast makeText(Context c, int id, int len) { return new Toast(c.getString(id)); } public void show() { String s = t.toString(); javax.swing.SwingUtilities.invokeLater(() -> shower.accept(s)); } }
