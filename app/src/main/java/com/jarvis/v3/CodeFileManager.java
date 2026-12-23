package com.jarvis.v3;

import android.content.Context;
import java.io.*;

public class CodeFileManager {
    private static File dir(Context c) {
        File b = c.getExternalFilesDir(null);
        File d = new File(b, "code");
        if (!d.exists()) d.mkdirs();
        return d;
    }
    public static boolean save(Context c, String name, String code) {
        try (FileWriter fw = new FileWriter(new File(dir(c), name))) {
            fw.write(code); return true;
        } catch (Throwable t) { return false; }
    }
    public static String read(Context c, String name) {
        try {
            File f = new File(dir(c), name);
            if (!f.exists()) return "";
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                String l; while ((l = br.readLine()) != null) sb.append(l).append("\n");
            }
            return sb.toString();
        } catch (Throwable t) { return ""; }
    }
    public static String list(Context c) {
        try {
            File[] fs = dir(c).listFiles();
            if (fs == null) return "[]";
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < fs.length; i++) {
                if (i > 0) sb.append(",");
                sb.append("\"").append(fs[i].getName()).append("\"");
            }
            return sb.append("]").toString();
        } catch (Throwable t) { return "[]"; }
    }
    public static boolean delete(Context c, String n) {
        try { return new File(dir(c), n).delete(); } catch (Throwable t) { return false; }
    }
    public static String dirPath(Context c) { return dir(c).getAbsolutePath(); }
}
