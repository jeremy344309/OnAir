package android.net;

/** Whether there is a connection, and whether it is paid by use (asked of Windows by the app). */
public class ConnectivityManager {
    public static volatile boolean online = true, metered = false;
    public Network getActiveNetwork() { return online ? new Network() : null; }
    public NetworkCapabilities getNetworkCapabilities(Network n) { return n == null ? null : new NetworkCapabilities(metered); }
    public boolean isActiveNetworkMetered() { return metered; }
}
