package android.os;

import java.io.*;

public class ParcelFileDescriptor implements Closeable { private final File f; public ParcelFileDescriptor(File f) { this.f = f; } public long getStatSize() { return f.length(); } @Override public void close() {} }
