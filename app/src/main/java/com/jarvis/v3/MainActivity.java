package com.jarvis.v3;

import android.annotation.SuppressLint;
import android.app.Activity;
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
    private SharedPreferences sp;
    private SecureKeyStore keyStore;
    private WebView jsEngine;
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
            buildUi();
            initJsEngine();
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
        append("You: " + text);
        String low = text.toLowerCase(Locale.ROOT);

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
     
