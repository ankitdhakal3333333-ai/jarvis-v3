package com.jarvis.v3;

import android.app.Dialog;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Iterator;
import java.util.Locale;

public class PluginEngine {
    private static MainActivity host;
    private static Dialog pluginDialog;
    private static WebView activePluginWebView;

    public static void init(MainActivity activity) { host = activity; }

    public static boolean handleInput(MainActivity act, String text, String low) {
        host = act;
        if (AgentAndCodeRouter.handle(host, text, low)) return true;
        if (low.startsWith("open plugin ") || low.startsWith("plugin खोल ")) {
            String nm = text.replaceFirst("(?i)^open plugin\s+", "").replaceFirst("(?i)^plugin खोल\s+", "").trim().toLowerCase(Locale.ROOT);
            String html = getPlugin(nm);
            if (html != null) openPluginUi(nm, html);
            else host.append("JARVIS: Plugin भेटिएन → " + nm);
            return true;
        }
        if (low.startsWith("feature बनाऊ") || low.startsWith("new chat")
                || low.startsWith("नयाँ chat") || low.startsWith("ui plugin:")
                || low.startsWith("plugin बनाऊ:") || low.startsWith("new plugin:")) {
            String desc = text;
            int c = text.indexOf(':');
            if (c > 0) desc = text.substring(c + 1).trim();
            generatePlugin(desc);
            return true;
        }
        if (low.startsWith("delete plugin ")) {
            String nm = text.substring(14).trim().toLowerCase(Locale.ROOT);
            try {
                JSONObject obj = getPlugins();
                obj.remove(nm);
                host.sp.edit().putString("ui_plugins", obj.toString()).apply();
                host.append("JARVIS: Plugin हटाइयो → " + nm);
            } catch (Throwable ignored) {}
            return true;
        }
        if (low.equals("plugins") || low.equals("plugin list")) {
            try {
                JSONObject obj = getPlugins();
                if (obj.length() == 0) host.append("JARVIS: कुनै plugin छैन।");
                else {
                    StringBuilder sb = new StringBuilder("Plugins:");
                    Iterator<String> it = obj.keys();
                    while (it.hasNext()) sb.append("\n• ").append(it.next());
                    host.append("JARVIS: " + sb);
                }
            } catch (Throwable ignored) {}
            return true;
        }
        return false;
    }
      private static JSONObject getPlugins() {
        try { return new JSONObject(host.sp.getString("ui_plugins", "{}")); }
        catch (Throwable t) { return new JSONObject(); }
    }

    private static void savePlugin(String name, String html) {
        try {
            JSONObject obj = getPlugins();
            obj.put(name.toLowerCase(Locale.ROOT), html);
            host.sp.edit().putString("ui_plugins", obj.toString()).apply();
        } catch (Throwable ignored) {}
    }

    private static String getPlugin(String name) {
        try { return getPlugins().optString(name.toLowerCase(Locale.ROOT), null); }
        catch (Throwable t) { return null; }
    }

    private static String stripFences(String s) {
        if (s == null) return "";
        s = s.trim();
        if (s.startsWith("```")) {
            int nl = s.indexOf('\n');
            if (nl > 0) s = s.substring(nl + 1);
            if (s.endsWith("```")) s = s.substring(0, s.length() - 3);
        }
        return s.trim();
    }

    private static void generatePlugin(String desc) {
        if (host == null) return;
        host.append("JARVIS: नयाँ UI feature लेख्दैछु…");
        String prompt = "Create a complete single-file HTML+CSS+JS mini-app for Android JARVIS.\n"
                + "Goal: " + desc + "\n"
                + "Reply ONLY as: [PLUGIN_UI] name ||| <full html>\n"
                + "Dark futuristic UI. JS can call jarvis.askAi(text) and receive reply in window.onJarvisReply(text). "
                + "Also can call jarvis.say, jarvis.toast, jarvis.openApp, jarvis.torch, jarvis.battery, jarvis.time, jarvis.closePlugin. "
                + "No external CDN, under 250 lines, valid HTML.";
        new Thread(() -> {
            String out;
            try {
                out = host.callChatApi(
                        host.sp.getString("api_url", "https://api.groq.com/openai/v1"),
                        host.sp.getString("api_model", "openai/gpt-oss-20b"),
                        host.keyStore.get("api_key"), prompt);
            } catch (Exception e) { out = "API error: " + e.getMessage(); }
            final String res = out;
            host.runOnUiThread(() -> {
                try {
                    if (res != null && res.contains("[PLUGIN_UI]") && res.contains("|||")) {
                        String part = res.substring(res.indexOf("[PLUGIN_UI]") + 11).trim();
                        int sep = part.indexOf("|||");
                        String name = part.substring(0, sep).trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
                        String html = stripFences(part.substring(sep + 3).trim());
                        savePlugin(name, html);
                        host.append("JARVIS: UI plugin तयार ✅ → " + name);
                        host.append("चलाउन: open plugin " + name);
                        host.speak("Plugin ready: " + name);
                        openPluginUi(name, html);
                    } else {
                        host.append("JARVIS: " + res);
                    }
                } catch (Throwable t) { host.append("JARVIS: plugin error: " + t); }
                host.saveHistory();
            });
        }).start();
    }

    private static void openPluginUi(String name, String html) {
        if (host == null) return;
        host.runOnUiThread(() -> {
            try {
                if (pluginDialog != null) { pluginDialog.dismiss(); pluginDialog = null; }
                Dialog d = new Dialog(host);
                d.requestWindowFeature(Window.FEATURE_NO_TITLE);
                WebView wv = new WebView(host);
                wv.getSettings().setJavaScriptEnabled(true);
                wv.setWebViewClient(new WebViewClient());
                wv.addJavascriptInterface(new Bridge(), "jarvis");
                wv.loadDataWithBaseURL("about:blank", html, "text/html", "UTF-8", null);
                d.setContentView(wv);
                Window w = d.getWindow();
                if (w != null) w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                d.setOnDismissListener(x -> { pluginDialog = null; activePluginWebView = null; });
                pluginDialog = d;
                activePluginWebView = wv;
                d.show();
                host.append("JARVIS: Plugin UI खोलियो → " + name);
            } catch (Throwable t) { host.append("JARVIS: plugin UI error: " + t); }
        });
    }

    public static class Bridge {
        @JavascriptInterface public void say(String t) { host.runOnUiThread(() -> host.speak(t)); }
        @JavascriptInterface public void toast(String t) { host.runOnUiThread(() -> host.toast(t)); }
        @JavascriptInterface public void openApp(String n) { host.runOnUiThread(() -> host.openApp(n)); }
        @JavascriptInterface public void torch(boolean on) { host.runOnUiThread(() -> host.setTorch(on)); }
        @JavascriptInterface public int battery() { return host.batteryPercent(); }
        @JavascriptInterface public String time() { return new SimpleDateFormat("h:mm a", Locale.getDefault()).format(new Date()); }
        @JavascriptInterface public String listCodeFiles() { return CodeFileManager.list(host); }
        @JavascriptInterface public String readCodeFile(String n) { return CodeFileManager.read(host, n); }
        @JavascriptInterface public boolean writeCodeFile(String n, String c) { return CodeFileManager.save(host, n, c); }
        @JavascriptInterface public boolean deleteCodeFile(String n) { return CodeFileManager.delete(host, n); }
        @JavascriptInterface public void closePlugin() { host.runOnUiThread(() -> { if (pluginDialog != null) pluginDialog.dismiss(); }); }

        @JavascriptInterface
        public void askAi(String prompt) {
            new Thread(() -> {
                String r;
                try {
                    r = host.callChatApi(
                            host.sp.getString("api_url", "https://api.groq.com/openai/v1"),
                            host.sp.getString("api_model", "openai/gpt-oss-20b"),
                            host.keyStore.get("api_key"), prompt);
                } catch (Exception e) { r = "AI error: " + e.getMessage(); }
                final String out = r;
                host.runOnUiThread(() -> {
                    try {
                        if (activePluginWebView != null) {
                            String js = "if(window.onJarvisReply)window.onJarvisReply("
                                    + JSONObject.quote(out) + ");";
                            activePluginWebView.evaluateJavascript(js, null);
                        }
                    } catch (Throwable ignored) {}
                });
            }).start();
        }
    }
}
