package android.text.format;

public class DateFormat { public static boolean is24HourFormat(android.content.Context c) { String p = ((java.text.SimpleDateFormat) java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, java.util.Locale.getDefault(java.util.Locale.Category.FORMAT))).toPattern(); return p.contains("H"); } }
