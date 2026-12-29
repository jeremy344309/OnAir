package android.os;

/** (Described as an older Android: the shared code then uses ordinary files and asks for no permissions.) */
public class Build { public static final String MANUFACTURER = "PC", MODEL = System.getProperty("os.arch", ""); public static final String[] SUPPORTED_ABIS = { "x86_64" }; public static class VERSION { public static final int SDK_INT = 28; public static final String RELEASE = System.getProperty("os.name", "") + " " + System.getProperty("os.version", ""); } }
