package com.jarvis.v3;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.os.Build;
import java.io.ByteArrayOutputStream;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.text.method.ScrollingMovementMethod;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public class MainActivity extends Activity {

    private static final int REQ_VOICE = 1001;
    private static final String PREF = "jarvis_mem";
    private static final String KEY_NAME = "user_name";
    private static final String KEY_HIST = "history";
    private static final String KEY_SKILLS = "local_skills";
    private static final String SECRET_KEY = "api_key";
    private static final String KEY_CTX = "chat_context";
    private static final String UPDATE_URL =
    "https://github.com/ankitdhakal3333333-ai/jarvis-v3/releases/download/latest/app-debug.apk";
    private static final String PREF_URL = "api_url";
    private static final String PREF_MODEL = "api_model";
    private static final String DEFAULT_URL = "https://api.groq.com/openai/v1";
    private static final String DEFAULT_MODEL = "openai/gpt-oss-20b";

    private TextView chatLog, statusView;
    private EditText input, etKey, etUrl, etModel;
    private ScrollView scrollView;
    private LinearLayout apiPanel;
    private Button btnSend;
    private TextToSpeech tts;
    private boolean ttsReady = false, busy = false, apiPanelVisible = false;
     SharedPreferences sp;
     SecureKeyStore keyStore;
    private WebView jsEngine;
    private android.app.Dialog pluginDialog = null;
    private BroadcastReceiver installReceiver;
    private boolean jsReady = false;

    // Auto-fix state
    private String lastSkillName = null;
    private String lastSkillCode = null;
    private String lastUserGoal = null;
    private int fixAttempts = 0;
    private static final int MAX_FIX_ATTEMPTS = 3;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            android.os.Process.killProcess(android.os.Process.myPid());
            System.exit(10);
        });
        super.onCreate(savedInstanceState);
        try {
            sp = getSharedPreferences(PREF, MODE_PRIVATE);
            keyStore = new SecureKeyStore(this);
            registerInstallReceiver();
            buildUi();
            initJsEngine();
            PluginEngine.init(this);
            updateStatus();
            initTts();
        } catch (Throwable t) {
            TextView tv = new TextView(this);
            tv.setText("Startup error:\n" + t);
            tv.setTextColor(Color.WHITE);
            tv.setBackgroundColor(Color.BLACK);
            tv.setPadding(24, 24, 24, 24);
            setContentView(tv);
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void initJsEngine() {
        try {
            jsEngine = new WebView(this);
            jsEngine.getSettings().setJavaScriptEnabled(true);
            jsEngine.setWebViewClient(new WebViewClient() {
                @Override public void onPageFinished(WebView view, String url) {
                    jsReady = true;
                }
            });
            jsEngine.addJavascriptInterface(new JsBridge(), "jarvis");
                    jsEngine.loadDataWithBaseURL("about:blank",
                "<html><body><script>window.jarvisReady=true;</script></body></html>",
                "text/html", "UTF-8", null);
        addContentView(jsEngine, new ViewGroup.LayoutParams(1, 1));
    } catch (Throwable ignored) {}
    }

    // ---------- JS BRIDGE ----------
    public class JsBridge {
        @JavascriptInterface public void openApp(String n) { runOnUiThread(() -> MainActivity.this.openApp(n)); }
        @JavascriptInterface public void torch(boolean on) { runOnUiThread(() -> setTorch(on)); }
        @JavascriptInterface public int battery() { return batteryPercent(); }
        @JavascriptInterface public String time() { return new SimpleDateFormat("h:mm a", Locale.getDefault()).format(new Date()); }
        @JavascriptInterface public void say(String t) { runOnUiThread(() -> { append("JARVIS: " + t); speak(t); saveHistory(); }); }
        @JavascriptInterface public void toast(String t) { runOnUiThread(() -> MainActivity.this.toast(t)); }
        @JavascriptInterface public void log(String t) { runOnUiThread(() -> append("⚙ " + t)); }
        @JavascriptInterface public void search(String q) { runOnUiThread(() -> openUrl("https://www.google.com/search?q=" + Uri.encode(q))); }
        @JavascriptInterface public void openUrl(String u) { runOnUiThread(() -> MainActivity.this.openUrl(u)); }
        @JavascriptInterface public void settings(String s) { runOnUiThread(() -> openSystemSettings(s)); }

        @JavascriptInterface
        public void onSuccess() {
            runOnUiThread(() -> {
                if (lastSkillName != null && lastSkillCode != null) {
                    saveSkill(lastSkillName, lastSkillCode);
                    append("JARVIS: Skill सफल भयो र सेभ भयो ✅ → " + lastSkillName);
                    saveHistory();
                }
                busy = false;
                if (btnSend != null) btnSend.setEnabled(true);
                updateStatus();
            });
        }

        @JavascriptInterface
        public void onError(String err) {
            runOnUiThread(() -> {
                append("JARVIS: ⚠️ Skill error: " + err);
                if (fixAttempts < MAX_FIX_ATTEMPTS && lastSkillCode != null) {
                    fixAttempts++;
                    append("JARVIS: 🔧 Auto-fix प्रयास " + fixAttempts + "/" + MAX_FIX_ATTEMPTS + "…");
                    askAiToFixSkill(lastSkillName, lastSkillCode, err, lastUserGoal);
                } else {
                    append("JARVIS: Auto-fix सकिएन। Script बिग्रिएको छ, पछि फेरि भन्नुहोस्।");
                    busy = false;
                    if (btnSend != null) btnSend.setEnabled(true);
                }
            });
        }
    }

    private void runJsSkill(String name, String code) {
        if (jsEngine == null) { toast("JS engine छैन"); return; }
        lastSkillName = name;
        lastSkillCode = code;
        fixAttempts = 0;
        busy = true;
        if (btnSend != null) btnSend.setEnabled(false);

        String codeJson;
        try { codeJson = JSONObject.quote(code); } catch (Throwable t) { codeJson = "\"\""; }

        String wrapper =
                "(function(){try{" +
                "var jarvis=window.jarvis;" +
                "var fn=new Function('jarvis', " + codeJson + ");" +
                "fn(jarvis);" +
                "jarvis.onSuccess();" +
                "}catch(e){jarvis.onError(e.name+': '+e.message);}" +
                "})();";

        jsEngine.post(() -> {
            try { jsEngine.evaluateJavascript(wrapper, null); }
            catch (Throwable t) { new JsBridge().onError(t.toString()); }
        });
    }

    private void askAiToFixSkill(String name, String badCode, String error, String goal) {
        final String key = keyStore.get(SECRET_KEY);
        if (key == null || key.isEmpty()) {
            append("JARVIS: AI key छैन, auto-fix गर्न सकिएन।");
            busy = false; if (btnSend != null) btnSend.setEnabled(true);
            return;
        }
        String prompt =
                "Fix this JavaScript skill code for Android JARVIS.\n" +
                "Skill name: " + name + "\n" +
                "User goal: " + (goal == null ? "" : goal) + "\n" +
                "Error: " + error + "\n" +
                "Broken code:\n" + badCode + "\n\n" +
                "Rules:\n" +
                "- Reply ONLY raw JavaScript code, no markdown, no explanation.\n" +
                "- JS receives object `jarvis` with methods:\n" +
                "  jarvis.openApp(\"youtube\"), jarvis.torch(true/false), jarvis.battery(), jarvis.time(),\n" +
                "  jarvis.say(\"text\"), jarvis.toast(\"text\"), jarvis.log(\"text\"),\n" +
                "  jarvis.search(\"query\"), jarvis.openUrl(\"https://...\"), jarvis.settings(\"wifi\")\n" +
                "- All calls are synchronous void except battery() -> int and time() -> string.\n" +
                "- Keep code short and safe.";

        new Thread(() -> {
            String fixed;
            try { fixed = stripFences(callChatApi(sp.getString(PREF_URL, DEFAULT_URL),
                    sp.getString(PREF_MODEL, DEFAULT_MODEL), key, prompt)); }
            catch (Exception e) { fixed = null; }
            final String out = fixed;
            runOnUiThread(() -> {
                if (out == null || out.trim().isEmpty()) {
                    append("JARVIS: Auto-fix failed (AI response खाली)।");
                    busy = false; if (btnSend != null) btnSend.setEnabled(true);
                    return;
                }
                append("JARVIS: 🔧 नयाँ code पाएँ, फेरि चलाउँदैछु…");
                runJsSkill(name, out);
            });
        }).start();
    }

    // ---------- UI ----------
    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0A0E27"));
        root.setPadding(dp(10), dp(10), dp(10), dp(10));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("JARVIS V3 • SELF-CODE");
        title.setTextColor(Color.parseColor("#00E5FF"));
        title.setTextSize(18);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(title);

        Button btnApiToggle = new Button(this);
        btnApiToggle.setText("⚙️");
        btnApiToggle.setOnClickListener(v -> {
            apiPanelVisible = !apiPanelVisible;
            apiPanel.setVisibility(apiPanelVisible ? View.VISIBLE : View.GONE);
        });
        header.addView(btnApiToggle);
        root.addView(header);

        statusView = new TextView(this);
        statusView.setTextSize(11);
        statusView.setPadding(0, dp(2), 0, dp(4));
        root.addView(statusView);

        apiPanel = new LinearLayout(this);
        apiPanel.setOrientation(LinearLayout.VERTICAL);
        apiPanel.setBackgroundColor(Color.parseColor("#141B3A"));
        apiPanel.setPadding(dp(8), dp(8), dp(8), dp(8));
        apiPanel.setVisibility(View.GONE);

        etUrl = new EditText(this);
        etUrl.setHint("AI Base URL");
        etUrl.setText(sp.getString(PREF_URL, DEFAULT_URL));
        etUrl.setTextColor(Color.WHITE);
        etUrl.setTextSize(12);
        etUrl.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        apiPanel.addView(etUrl);

        etModel = new EditText(this);
        etModel.setHint("AI Model");
        etModel.setText(sp.getString(PREF_MODEL, DEFAULT_MODEL));
        etModel.setTextColor(Color.WHITE);
        etModel.setTextSize(12);
        apiPanel.addView(etModel);

        etKey = new EditText(this);
        etKey.setHint("AI API Key");
        etKey.setTextColor(Color.WHITE);
        etKey.setTextSize(12);
        etKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        apiPanel.addView(etKey);

        LinearLayout apiBtns = new LinearLayout(this);
        Button btnSave = new Button(this);
        btnSave.setText("Save");
        btnSave.setTextSize(12);
        btnSave.setOnClickListener(v -> saveApi());
        apiBtns.addView(btnSave);

        Button btnTest = new Button(this);
        btnTest.setText("Test AI");
        btnTest.setTextSize(12);
        btnTest.setOnClickListener(v -> testApi());
        apiBtns.addView(btnTest);

        Button btnSkills = new Button(this);
        btnSkills.setText("Skills");
        btnSkills.setTextSize(12);
        btnSkills.setOnClickListener(v -> listSkills());
        apiBtns.addView(btnSkills);
        Button btnUpdate = new Button(this);
btnUpdate.setText("Update APK");
btnUpdate.setTextSize(12);
btnUpdate.setOnClickListener(v -> downloadAndInstallUpdate());
apiBtns.addView(btnUpdate);

        apiPanel.addView(apiBtns);
        root.addView(apiPanel);

        scrollView = new ScrollView(this);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        svLp.topMargin = dp(6);
        scrollView.setLayoutParams(svLp);
        scrollView.setBackgroundColor(Color.parseColor("#141B3A"));

        chatLog = new TextView(this);
        chatLog.setTextColor(Color.WHITE);
        chatLog.setTextSize(15);
        chatLog.setPadding(dp(10), dp(10), dp(10), dp(10));
        chatLog.setMovementMethod(new ScrollingMovementMethod());
        String oldHist = sp.getString(KEY_HIST, "");
        chatLog.setText(oldHist.isEmpty() ? "JARVIS: Ready. Type or tap 🎤\n" : oldHist + "\nJARVIS: Ready again.\n\n");
        scrollView.addView(chatLog);
        root.addView(scrollView);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, 0);

        input = new EditText(this);
        input.setHint("Command / Skill बनाउनुहोस्…");
        input.setHintTextColor(Color.parseColor("#8B95B5"));
        input.setTextColor(Color.WHITE);
        input.setBackgroundColor(Color.parseColor("#141B3A"));
        input.setPadding(dp(10), dp(10), dp(10), dp(10));
        input.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(input);

        Button btnVoice = new Button(this);
        btnVoice.setText("🎤");
        btnVoice.setOnClickListener(v -> launchVoice());
        row.addView(btnVoice);

        btnSend = new Button(this);
        btnSend.setText("Send");
        btnSend.setOnClickListener(v -> sendInput());
        row.addView(btnSend);

        root.addView(row);
        setContentView(root);
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private void initTts() {
        try {
            tts = new TextToSpeech(this, status -> {
                if (status == TextToSpeech.SUCCESS && tts != null) {
                    ttsReady = true;
                    try {
                        int res = tts.setLanguage(new Locale("ne", "NP"));
                        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED)
                            tts.setLanguage(Locale.US);
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    // ---------- SETTINGS ----------
    private void saveApi() {
        String url = etUrl.getText().toString().trim();
        String model = etModel.getText().toString().trim();
        String key = etKey.getText().toString().trim();
        if (url.isEmpty()) url = DEFAULT_URL;
        if (model.isEmpty()) model = DEFAULT_MODEL;
        sp.edit().putString(PREF_URL, url).putString(PREF_MODEL, model).apply();
        if (!key.isEmpty()) keyStore.put(SECRET_KEY, key);
        updateStatus();
        toast("Saved ✅");
    }

    private void updateStatus() {
        String key = null;
        try { key = keyStore.get(SECRET_KEY); } catch (Throwable ignored) {}
        boolean online = key != null && !key.isEmpty();
        statusView.setText((online ? "🟢 AI Ready" : "🟡 Offline")
                + " | Model: " + sp.getString(PREF_MODEL, DEFAULT_MODEL)
                + " | Skills: " + getSkills().length());
        statusView.setTextColor(online ? Color.parseColor("#4ADE80") : Color.parseColor("#FBBF24"));
    }

    private void testApi() {
        saveApi();
        final String key = keyStore.get(SECRET_KEY);
        if (key == null || key.isEmpty()) { toast("AI Key हाल्नुहोस्"); return; }
        toast("Testing…");
        new Thread(() -> {
            String r;
            try {
                r = callChatApi(sp.getString(PREF_URL, DEFAULT_URL),
                        sp.getString(PREF_MODEL, DEFAULT_MODEL), key, "Reply only: OK");
            } catch (Exception e) { r = "❌ " + e.getMessage(); }
            final String out = r;
            runOnUiThread(() -> toast(out.length() > 100 ? out.substring(0, 100) : out));
        }).start();
    }

    // ---------- SKILL STORAGE ----------
    private JSONObject getSkills() {
        try { return new JSONObject(sp.getString(KEY_SKILLS, "{}")); }
        catch (Throwable e) { return new JSONObject(); }
    }

    private void saveSkill(String name, String code) {
        try {
            JSONObject obj = getSkills();
            obj.put(name.toLowerCase(Locale.ROOT).trim(), code);
            sp.edit().putString(KEY_SKILLS, obj.toString()).apply();
        } catch (Throwable ignored) {}
    }
    private void saveToContext(String role, String content) {
    try {
        JSONArray arr = new JSONArray(sp.getString(KEY_CTX, "[]"));
        JSONObject o = new JSONObject();
        o.put("role", role);
        o.put("content", content);
        arr.put(o);
        if (arr.length() > 8) {
            JSONArray next = new JSONArray();
            for (int i = arr.length() - 8; i < arr.length(); i++) next.put(arr.get(i));
            arr = next;
        }
        sp.edit().putString(KEY_CTX, arr.toString()).apply();
    } catch (Throwable ignored) {}
}

private JSONArray loadContext() {
    try { return new JSONArray(sp.getString(KEY_CTX, "[]")); }
    catch (Throwable e) { return new JSONArray(); }
}


    private String findSkill(String raw) {
        try {
            JSONObject obj = getSkills();
            String low = raw.toLowerCase(Locale.ROOT).trim();
            if (obj.has(low)) return obj.getString(low);
            Iterator<String> it = obj.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (low.startsWith(k) || low.contains("run " + k) || low.equals("चलाऊ " + k))
                    return obj.getString(k);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private void listSkills() {
        try {
            JSONObject obj = getSkills();
            if (obj.length() == 0) { append("JARVIS: कुनै skill छैन।"); return; }
            StringBuilder sb = new StringBuilder("Skills: ");
            Iterator<String> it = obj.keys();
            while (it.hasNext()) sb.append("\n• ").append(it.next());
            append("JARVIS:" + sb);
        } catch (Throwable ignored) {}
    }

    // ---------- SEND ----------
    private void sendInput() {
        if (busy) { toast("व्यस्त छ…"); return; }
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        input.setText("");
        saveToContext("user", text);
        append("You: " + text);
        String low = text.toLowerCase(Locale.ROOT);
        // --- Termux commands ---
if (low.startsWith("termux:") || low.startsWith("shell:")
        || low.startsWith("टर्मक्स:")) {
    int c = text.indexOf(':');
    String cmd = c > 0 ? text.substring(c + 1).trim() : text;
    if (cmd.isEmpty()) { append("JARVIS: format → termux: <shell command>"); }
    else if (!TermuxBridge.isInstalled(this)) {
        append("JARVIS: Termux install गर्नुहोस् (F-Droid बाट)");
    } else {
        boolean ok = TermuxBridge.runCommand(this,
                TermuxBridge.defaultWorkdir(), cmd, false);
        append(ok ? ("JARVIS: ⚡ Termux → " + cmd)
                  : "JARVIS: Termux सँग connect भएन (allow-external-apps=true सेट गर्नुहोस्)");
        speak(ok ? "Termux command sent" : "Termux connect failed");
    }
    saveHistory();
    return;
}

// --- Git shortcut (JARVIS repo push) ---
if (low.equals("git push") || low.equals("push code")
        || low.equals("jarvis push")) {
    if (!TermuxBridge.isInstalled(this)) {
        append("JARVIS: Termux install गर्नुहोस्"); saveHistory(); return;
    }
    String cmd = "cd " + TermuxBridge.defaultWorkdir()
            + " && git add -A && git commit -m \"JARVIS auto update "
            + System.currentTimeMillis() + "\" || true && git push";
    TermuxBridge.runCommand(this, TermuxBridge.defaultWorkdir(), cmd, false);
    append("JARVIS: 🚀 GitHub मा push गर्दैछु…");
    append("पछि 'update apk' भन्नुहोस् (२–३ मिनेटपछि)");
    speak("Git push sent");
    saveHistory();
    return;
}

if (low.equals("git pull") || low.equals("jarvis pull")) {
    if (!TermuxBridge.isInstalled(this)) {
        append("JARVIS: Termux install गर्नुहोस्"); saveHistory(); return;
    }
    TermuxBridge.runCommand(this, TermuxBridge.defaultWorkdir(),
            "git pull", false);
    append("JARVIS: ⬇️ GitHub बाट pull गर्दैछु…");
    saveHistory();
    return;
}

if (low.equals("termux open")) {
    try {
        Intent i = getPackageManager().getLaunchIntentForPackage("com.termux");
        if (i != null) startActivity(i);
        else append("JARVIS: Termux install गर्नुहोस्");
    } catch (Throwable t) { append("JARVIS: Termux खोल्न सकिएन"); }
    saveHistory();
    return;
}
        if (PluginEngine.handleInput(this, text, low)) { saveHistory(); return; }
        if (low.equals("update") || low.equals("update apk") || low.contains("अपडेट")) {
    downloadAndInstallUpdate();
    saveHistory();
    return;
        }

        if (low.equals("skills") || low.contains("skill list")) { listSkills(); saveHistory(); return; }

        // Delete skill
        if (low.startsWith("delete skill ") || low.startsWith("skill delete ")) {
            String nm = low.replace("delete skill ", "").replace("skill delete ", "").trim();
            try {
                JSONObject obj = getSkills();
                if (obj.has(nm)) { obj.remove(nm); sp.edit().putString(KEY_SKILLS, obj.toString()).apply();
                    append("JARVIS: Skill हटाइयो → " + nm); updateStatus(); }
                else append("JARVIS: Skill भेटिएन → " + nm);
            } catch (Throwable ignored) {}
            saveHistory(); return;
        }

        // Run existing skill
        String skillCode = findSkill(text);
        if (skillCode != null) {
            lastUserGoal = text;
            append("JARVIS: ⚡ Skill चलाउँदैछु…");
     
        saveHistory();
        runJsSkill(text, skillCode);
        return;
    }

    // Local commands
    String local = processLocal(text);
    if (local != null) { append("JARVIS: " + local); speak(local); saveHistory(); return; }

    // AI / Create new skill
    final String key = keyStore.get(SECRET_KEY);
    if (key == null || key.isEmpty()) {
        append("JARVIS: AI key छैन। ⚙️ मा key हाल्नुहोस्।");
        saveHistory(); return;
    }

    busy = true; if (btnSend != null) btnSend.setEnabled(false);
    append("JARVIS: सोच्दैछु…");
    lastUserGoal = text;
    new Thread(() -> {
        String result;
        try { result = callChatApi(sp.getString(PREF_URL, DEFAULT_URL),
                sp.getString(PREF_MODEL, DEFAULT_MODEL), key, text); }
        catch (Exception e) { result = "API error: " + e.getMessage(); }
        final String out = result;
        runOnUiThread(() -> handleAiResponse(out));
    }).start();
}

private void handleAiResponse(String out) {
    try {
        if (out != null && out.contains("[SKILL]") && out.contains("|||")) {
            String part = out.substring(out.indexOf("[SKILL]") + 7).trim();
            int sep = part.indexOf("|||");
            String name = part.substring(0, sep).trim().toLowerCase(Locale.ROOT);
            String code = stripFences(part.substring(sep + 3).trim());
            append("JARVIS: नयाँ skill बन्दैछ → " + name);
            runJsSkill(name, code);
            saveHistory();
            return;
        }
    } catch (Throwable ignored) {}

    append("JARVIS: " + out);
    saveToContext("assistant", out);
    speak(out);
    saveHistory();
    busy = false; if (btnSend != null) btnSend.setEnabled(true);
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
     String callChatApi(String baseUrl, String model, String apiKey, String prompt) throws Exception {
    String base = baseUrl.trim();
    while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
    String endpoint;
    if (base.endsWith("/chat/completions")) endpoint = base;
    else if (base.endsWith("/v1") || base.endsWith("/openai") || base.endsWith("/api"))
        endpoint = base + "/chat/completions";
    else endpoint = base + "/v1/chat/completions";

    HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
    conn.setRequestMethod("POST");
    conn.setConnectTimeout(15000);
    conn.setReadTimeout(60000);
    conn.setRequestProperty("Content-Type", "application/json");
    conn.setRequestProperty("Authorization", "Bearer " + apiKey);
    conn.setRequestProperty("Connection", "close");
    conn.setDoOutput(true);

    String userName = sp.getString(KEY_NAME, "User");
    String sysContent =
            "You are JARVIS V3 self-coding Android AI. User name is " + userName + ". Reply briefly. " +
            "If user asks to create/update an automation or skill, reply ONLY with: " +
            "[SKILL] skill_name ||| javascript_code " +
            "Available JS object `jarvis` methods: openApp(\"youtube\"), torch(true/false), battery(), time(), " +
            "say(\"text\"), toast(\"text\"), log(\"text\"), search(\"query\"), openUrl(\"https://...\"), settings(\"wifi\"). " +
            "No markdown fences, no explanation. Else answer normally in 1-2 sentences.";

    JSONObject body = new JSONObject();
    body.put("model", model);
    JSONArray msgs = new JSONArray();
    JSONObject sys = new JSONObject();
    sys.put("role", "system");
    sys.put("content", sysContent);
    msgs.put(sys);
        if (!prompt.startsWith("Reply only:") && !prompt.startsWith("Fix this JavaScript")) {
    JSONArray ctx = loadContext();
    for (int i = 0; i < ctx.length(); i++) msgs.put(ctx.get(i));
        }
    JSONObject user = new JSONObject();
    user.put("role", "user");
    user.put("content", prompt);
    msgs.put(user);
    body.put("messages", msgs);
    body.put("max_tokens", 4096);
    if (model.toLowerCase(Locale.ROOT).contains("gpt-oss"))
        body.put("reasoning_effort", "low");

    try (OutputStream os = conn.getOutputStream()) {
        os.write(body.toString().getBytes(StandardCharsets.UTF_8));
    }
    int code = conn.getResponseCode();
    if (code != 200)
        throw new Exception("HTTP " + code + ": " + truncate(readStream(conn.getErrorStream()), 120));
    JSONObject json = new JSONObject(readStream(conn.getInputStream()));
    return json.getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content").trim();
}

private static String readStream(java.io.InputStream is) throws Exception {
    if (is == null) return "";
    StringBuilder sb = new StringBuilder();
    try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
    }
    return sb.toString();
}

private static String truncate(String s, int n) {
    return s == null ? "" : (s.length() <= n ? s : s.substring(0, n) + "…");
}
private void registerInstallReceiver() {
    installReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) startActivity(confirm);
            } else if (status == PackageInstaller.STATUS_SUCCESS) {
                toast("APK install भयो ✅");
            } else {
                toast("Install status: " + status);
            }
        }
    };
    IntentFilter f = new IntentFilter("com.jarvis.v3.INSTALL_RESULT");
    if (Build.VERSION.SDK_INT >= 33) registerReceiver(installReceiver, f, Context.RECEIVER_NOT_EXPORTED);
    else registerReceiver(installReceiver, f);
}

private void downloadAndInstallUpdate() {
    append("JARVIS: नयाँ APK डाउनलोड गर्दैछु…");
    new Thread(() -> {
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(UPDATE_URL).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(60000);
            conn.setRequestProperty("User-Agent", "JarvisV3");
            int code = conn.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            try (java.io.InputStream in = conn.getInputStream()) {
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            }
            byte[] apkBytes = bos.toByteArray();
            if (apkBytes.length < 10000) throw new Exception("APK सानो छ");
            runOnUiThread(() -> append("JARVIS: डाउनलोड भयो (" + (apkBytes.length / 1024) + " KB) → Installer खोल्दैछु…"));
            installApkBytes(apkBytes);
        } catch (Exception e) {
            String err = e.getMessage();
            runOnUiThread(() -> { append("JARVIS: update error: " + err); toast("Update error: " + err); });
        }
    }).start();
}

private void installApkBytes(byte[] apkBytes) {
    try {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            toast("Settings मा 'Install unknown apps' Allow गर्नुहोस्");
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()));
            startActivity(i);
            return;
        }
        PackageInstaller pi = getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        int sessionId = pi.createSession(params);
        PackageInstaller.Session session = pi.openSession(sessionId);
        try (OutputStream out = session.openWrite("jarvis.apk", 0, apkBytes.length)) {
            out.write(apkBytes);
            session.fsync(out);
        }
        Intent resultIntent = new Intent("com.jarvis.v3.INSTALL_RESULT");
        resultIntent.setPackage(getPackageName());
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        PendingIntent piIntent = PendingIntent.getBroadcast(this, sessionId, resultIntent, flags);
        session.commit(piIntent.getIntentSender());
        session.close();
    } catch (Exception e) {
        toast("Install error: " + e.getMessage());
    }
}
private String processLocal(String raw) {
    String s = raw.trim().toLowerCase(Locale.ROOT);
    if (s.startsWith("termux:") || s.startsWith("shell:")
        || s.startsWith("git push") || s.startsWith("git pull")
        || s.startsWith("termux open") || s.startsWith("push code")
        || s.startsWith("jarvis push") || s.startsWith("jarvis pull"))
    return null;
    if (s.startsWith("my name is ") || s.startsWith("mero naam ")) {
        String name = raw.trim().substring(s.startsWith("my name is ") ? 11 : 10).trim();
        if (!name.isEmpty()) { sp.edit().putString(KEY_NAME, name).apply(); return "Nice to meet you, " + name + "."; }
    }
    if (s.contains("what is my name") || s.contains("mero naam ke") || s.contains("who am i") || s.contains("मेरो नाम")) {
        String n = sp.getString(KEY_NAME, null);
        return n == null ? "I don't know your name yet." : "You are " + n + ".";
    }
    if (s.startsWith("open ") || s.startsWith("khol ") || s.startsWith("launch ")) {
        int cut = s.startsWith("open ") ? 5 : s.startsWith("khol ") ? 5 : 7;
        String app = raw.trim().substring(cut).trim();
        return openApp(app) ? "Opening " + app + "." : "App '" + app + "' भेटिएन।";
    }
    if (s.equals("time") || s.startsWith("time ") || s.contains("samaya"))
        return "It's " + new SimpleDateFormat("h:mm a", Locale.getDefault()).format(new Date()) + ".";
    if (s.contains("battery") || s.contains("charge")) {
        int p = batteryPercent();
        return p < 0 ? "Battery पढ्न सकिएन।" : "Battery at " + p + "%.";
    }
    if (s.contains("flashlight") || s.contains("torch") || s.contains("batti")) {
        boolean off = s.contains("off") || s.contains("band");
        return setTorch(!off) ? ("Flashlight " + (off ? "off." : "on.")) : "Flashlight भएन।";
    }
    if (s.equals("help") || s.contains("what can you do"))
        return "Local: open apps/time/battery/torch. AI: 'skill बनाऊ: ...' वा 'morning routine बनाऊ'।";
    return null;
}
         boolean openApp(String nameFragment) {
        try {
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            PackageManager pm = getPackageManager();
            List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
            String needle = nameFragment.toLowerCase(Locale.ROOT).trim();
            String pkgGuess = null;
            if (needle.contains("youtube")) pkgGuess = "com.google.android.youtube";
            else if (needle.contains("whatsapp")) pkgGuess = "com.whatsapp";
            else if (needle.contains("facebook")) pkgGuess = "com.facebook.katana";
            else if (needle.contains("instagram")) pkgGuess = "com.instagram.android";
            for (ResolveInfo ri : apps) {
                String pkg = ri.activityInfo.packageName;
                String pkgLow = pkg.toLowerCase(Locale.ROOT);
                CharSequence label = ri.loadLabel(pm);
                String labelLow = label != null ? label.toString().toLowerCase(Locale.ROOT) : "";
                if ((pkgGuess != null && pkgLow.equals(pkgGuess)) || labelLow.contains(needle) || pkgLow.contains(needle)) {
                    Intent launch = new Intent(Intent.ACTION_MAIN);
                    launch.addCategory(Intent.CATEGORY_LAUNCHER);
                    launch.setClassName(pkg, ri.activityInfo.name);
                    launch.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(launch);
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private void openUrl(String url) {
        try { Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url)); i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); }
        catch (Throwable ignored) {}
    }

    private void openSystemSettings(String what) {
        String action = Settings.ACTION_SETTINGS;
        String w = what.toLowerCase(Locale.ROOT);
        if (w.contains("wifi")) action = Settings.ACTION_WIFI_SETTINGS;
        else if (w.contains("bluetooth")) action = Settings.ACTION_BLUETOOTH_SETTINGS;
        else if (w.contains("location")) action = Settings.ACTION_LOCATION_SOURCE_SETTINGS;
        else if (w.contains("sound")) action = Settings.ACTION_SOUND_SETTINGS;
        else if (w.contains("display")) action = Settings.ACTION_DISPLAY_SETTINGS;
        else if (w.contains("battery")) action = "android.settings.BATTERY_SAVER_SETTINGS";
        else if (w.contains("app")) action = Settings.ACTION_APPLICATION_SETTINGS;
        try { Intent i = new Intent(action); i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); }
        catch (Throwable ignored) {}
    }

     int batteryPercent() {
        try { BatteryManager bm = (BatteryManager) getSystemService(Context.BATTERY_SERVICE);
            return bm == null ? -1 : bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY); }
        catch (Throwable e) { return -1; }
    }

     boolean setTorch(boolean on) {
        try {
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return false;
            String[] ids = cm.getCameraIdList();
            if (ids.length == 0) return false;
            cm.setTorchMode(ids[0], on);
            return true;
        } catch (Throwable e) { return false; }
    }

     void append(String line) { chatLog.append(line + "\n\n"); scrollView.post(() -> scrollView.fullScroll(View.FOCUS_DOWN)); }
     void saveHistory() { String h = chatLog.getText().toString(); if (h.length() > 4000) h = h.substring(h.length() - 4000); sp.edit().putString(KEY_HIST, h).apply(); }
     void speak(String text) { if (ttsReady && tts != null) { try { tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jv3"); } catch (Throwable ignored) {} } }
     void toast(String msg) { runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()); }

    private void launchVoice() {
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toString());
            startActivityForResult(i, REQ_VOICE);
        } catch (Throwable e) { toast("Voice recognizer छैन।"); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_VOICE && res == RESULT_OK && data != null) {
            ArrayList<String> list = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (list != null && !list.isEmpty()) { input.setText(list.get(0)); sendInput(); }
        }
    }

    @Override
    protected void onDestroy() {
        if (tts != null) { try { tts.stop(); tts.shutdown(); } catch (Throwable ignored) {} }
        if (jsEngine != null) { try { jsEngine.destroy(); } catch (Throwable ignored) {} }
        if (installReceiver != null) { try { unregisterReceiver(installReceiver); } catch (Throwable ignored) {} }
        super.onDestroy();
    }

    static class SecureKeyStore {
        private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
        private static final String KEY_ALIAS = "jarvis_master_key_v1";
        private static final String TRANSFORMATION = "AES/GCM/NoPadding";
        private static final int GCM_IV_LENGTH = 12;
        private static final int GCM_TAG_BITS = 128;
        private final SharedPreferences sp;

        SecureKeyStore(Context ctx) {
            this.sp = ctx.getApplicationContext().getSharedPreferences("jarvis_secrets", Context.MODE_PRIVATE);
            try { ensureMasterKey(); } catch (Throwable ignored) {}
        }

        private void ensureMasterKey() {
            try {
                KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE);
                ks.load(null);
                if (ks.containsAlias(KEY_ALIAS)) return;
                KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
                kg.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256).build());
                kg.generateKey();
            } catch (Throwable ignored) {}
        }

        boolean put(String key, String plaintext) {
            if (plaintext == null || plaintext.isEmpty()) { sp.edit().remove(key).apply(); return true; }
            try {
                SecretKey sk = getMasterKey();
                if (sk == null) {
                    sp.edit().putString(key, Base64.encodeToString(plaintext.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP)).apply();
                    return true;
                }
                Cipher c = Cipher.getInstance(TRANSFORMATION);
                c.init(Cipher.ENCRYPT_MODE, sk);
                byte[] iv = c.getIV();
                byte[] ct = c.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
                byte[] combined = new byte[iv.length + ct.length];
                System.arraycopy(iv, 0, combined, 0, iv.length);
                System.arraycopy(ct, 0, combined, iv.length, ct.length);
                sp.edit().putString(key, Base64.encodeToString(combined, Base64.NO_WRAP)).apply();
                return true;
            } catch (Throwable e) { return false; }
        }

        String get(String key) {
            String stored = sp.getString(key, null);
            if (stored == null) return null;
            try {
                byte[] combined = Base64.decode(stored, Base64.NO_WRAP);
                if (combined.length < GCM_IV_LENGTH + 16) return new String(combined, StandardCharsets.UTF_8);
                byte[] iv = new byte[GCM_IV_LENGTH];
                byte[] ct = new byte[combined.length - GCM_IV_LENGTH];
                System.arraycopy(combined, 0, iv, 0, GCM_IV_LENGTH);
                System.arraycopy(combined, GCM_IV_LENGTH, ct, 0, ct.length);
                SecretKey sk = getMasterKey();
                if (sk == null) return null;
                Cipher c = Cipher.getInstance(TRANSFORMATION);
                c.init(Cipher.DECRYPT_MODE, sk, new GCMParameterSpec(GCM_TAG_BITS, iv));
                return new String(c.doFinal(ct), StandardCharsets.UTF_8);
            } catch (Throwable e) { return null; }
        }

        void remove(String key) { sp.edit().remove(key).apply(); }

        private SecretKey getMasterKey() {
            try { KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE); ks.load(null); return (SecretKey) ks.getKey(KEY_ALIAS, null); }
            catch (Throwable e) { return null; }
        }
    }
}
