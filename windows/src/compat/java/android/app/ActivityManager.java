package android.app;

import java.util.*;

public class ActivityManager {
    public static class MemoryInfo { public long availMem, totalMem, threshold; public boolean lowMemory; }
    public void getMemoryInfo(MemoryInfo m) {
        try {
            com.sun.management.OperatingSystemMXBean b = (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
            m.totalMem = b.getTotalMemorySize(); m.availMem = b.getFreeMemorySize();
        } catch (Throwable t) { m.totalMem = 8L << 30; m.availMem = 4L << 30; }
        m.threshold = 300L << 20; m.lowMemory = m.availMem < m.threshold;
    }
    public boolean isLowRamDevice() { return false; }
    public int getMemoryClass() { return 512; }
    public List<ApplicationExitInfo> getHistoricalProcessExitReasons(String name, int pid, int most) { return Collections.emptyList(); }
}
