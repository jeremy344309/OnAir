package android.net;

public class NetworkCapabilities { public static final int NET_CAPABILITY_VALIDATED = 16, NET_CAPABILITY_NOT_METERED = 11, NET_CAPABILITY_INTERNET = 12, TRANSPORT_WIFI = 1, TRANSPORT_CELLULAR = 0, TRANSPORT_ETHERNET = 3, TRANSPORT_VPN = 4; private final boolean metered; NetworkCapabilities(boolean m) { metered = m; } public boolean hasCapability(int c) { return c != NET_CAPABILITY_NOT_METERED || !metered; } public boolean hasTransport(int t) { return t == TRANSPORT_ETHERNET; } }
