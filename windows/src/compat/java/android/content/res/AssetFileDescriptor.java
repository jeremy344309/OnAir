package android.content.res;

import java.io.*;

public class AssetFileDescriptor implements Closeable { private final RandomAccessFile f; private final long len; AssetFileDescriptor(File x) throws IOException { f = new RandomAccessFile(x, "r"); len = x.length(); }
    public FileDescriptor getFileDescriptor() { try { return f.getFD(); } catch (IOException e) { throw new UncheckedIOException(e); } } public long getStartOffset() { return 0; } public long getDeclaredLength() { return len; } public long getLength() { return len; } @Override public void close() throws IOException { f.close(); } }
