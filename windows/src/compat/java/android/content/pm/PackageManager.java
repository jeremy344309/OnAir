package android.content.pm;

public class PackageManager { public static final int PERMISSION_GRANTED = 0, GET_SIGNATURES = 64, GET_SIGNING_CERTIFICATES = 0x08000000; public static final String FEATURE_LEANBACK = "tv", FEATURE_PICTURE_IN_PICTURE = "android.software.picture_in_picture"; public PackageInfo getPackageInfo(String name, int flags) { return new PackageInfo(); } public boolean hasSystemFeature(String f) { return FEATURE_PICTURE_IN_PICTURE.equals(f); } }
