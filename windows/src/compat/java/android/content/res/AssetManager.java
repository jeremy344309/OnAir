package android.content.res;

import java.io.*;

/** The app's own data. Large models lie beside the app as files; they were turned into the form the computer's library reads. */
public class AssetManager {
    private final File models; public AssetManager(File models) { this.models = models; }
    private File file(String name) { return new File(models, name.substring(name.lastIndexOf('/') + 1).replace(".tflite", ".onnx")); }
    public InputStream open(String name) throws IOException { if (name.startsWith("models/") && file(name).exists()) return new FileInputStream(file(name)); InputStream s = AssetManager.class.getResourceAsStream("/assets/" + name); if (s == null) throw new FileNotFoundException(name); return s; }
    public AssetFileDescriptor openFd(String name) throws IOException { File f = file(name); if (!f.exists()) throw new FileNotFoundException(name); return new AssetFileDescriptor(f); }
}
