package android.content.res;

import java.util.Locale;

public class Configuration {
    public static final int UI_MODE_TYPE_NORMAL = 1, UI_MODE_TYPE_TELEVISION = 4, ORIENTATION_PORTRAIT = 1, ORIENTATION_LANDSCAPE = 2;
    public static class Locales { private final Locale l; Locales(Locale l) { this.l = l; } public Locale get(int i) { return l; } public int size() { return 1; } }
    private Locale locale = Locale.getDefault(); public int screenWidthDp = 1200, screenHeightDp = 800, smallestScreenWidthDp = 800, orientation = ORIENTATION_LANDSCAPE, uiMode = UI_MODE_TYPE_NORMAL; public float fontScale = 1f;
    public Configuration() {} public Configuration(Configuration o) { locale = o.locale; screenWidthDp = o.screenWidthDp; screenHeightDp = o.screenHeightDp; smallestScreenWidthDp = o.smallestScreenWidthDp; orientation = o.orientation; uiMode = o.uiMode; fontScale = o.fontScale; }
    public Locales getLocales() { return new Locales(locale); } public void setLocale(Locale l) { locale = l; } public void setLayoutDirection(Locale l) {}
}
