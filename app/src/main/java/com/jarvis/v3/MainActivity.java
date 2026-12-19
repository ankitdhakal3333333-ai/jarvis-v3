package com.jarvis.v3;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.hardware.camera2.CameraManager;
import android.os.BatteryManager;
import android.os.Bundle;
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
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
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
    private static final String SECRET_KEY = "api_key";
    private static final String PREF_URL = "api_url";
    private static final String PREF_MODEL = "api_model";
    private static final String DEFAULT_URL = "https://api.groq.com/openai/v1";
    private static final String DEFAULT_MODEL = "llama-3.1-8b-instant";

    private TextView chatLog, statusView;
    private EditText input, etKey, etUrl, etModel;
    private ScrollView scrollView;
    private LinearLayout apiPanel;
    private Button btnSend;
    private TextToSpeech tts;
    private boolean ttsReady = false, busy = false, apiPanelVisible = false;
    private SharedPreferences sp;
    private SecureKeyStore keyStore;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                File dir = getExternalFilesDir(null);
                File f = new File(dir != null ? dir : getFilesDir(), "jarvis_crash.txt");
                FileWriter fw = new FileWriter(f, false);
                fw.write("CRASH: " + throwable.toString() + "\n\n");
                for (StackTraceElement el : throwable.getStackTrace()) {
                    fw.write(el.toString() + "\n");
                }
                fw.flush();
                fw.close();
            } catch (Throwable ignored) {}
            android.os.Process.killProcess(android.os.Process.myPid());
            System.exit(10);
        });

        super.onCreate(savedInstanceState);

        try {
            sp = getSharedPreferences(PREF, MODE_PRIVATE);
            keyStore = new SecureKeyStore(this);
            buildUi();
            updateStatus();
            initTts();
        } catch (Throwable t) {
            TextView tv = new TextView(this);
            tv.setText("Startup error:\n" + t.toString());
            tv.setTextColor(Color.WHITE);
            tv.setBackgroundColor(Color.BLACK);
            tv.setPadding(24, 24, 24, 24);
            setContentView(tv);
        }
    }

    private void initTts() {
        try {
            tts = new TextToSpeech(this, status -> {
                if (status == TextToSpeech.SUCCESS && tts != null) {
                    ttsReady = true;
                    try {
                        int res = tts.setLanguage(new Locale("ne", "NP"));
                        if (res == TextToSpeech.LANG_MISSING_DATA
                                || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                            tts.setLanguage(Locale.US);
                        }
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0A0E27"));
        root.setPadding(dp(10), dp(10), dp(10), dp(10));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("JARVIS V3");
        title.setTextColor(Color.parseColor("#00E5FF"));
        title.setTextSize(20);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(title);

        Button btnApiToggle = new Button(this);
        btnApiToggle.setText("🔑 API");
        btnApiToggle.setTextSize(12);
        btnApiToggle.setOnClickListener(v -> {
            apiPanelVisible = !apiPanelVisible;
            if (apiPanel != null)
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
        etUrl.setHint("Base URL");
        etUrl.setText(sp.getString(PREF_URL, DEFAULT_URL));
        etUrl.setTextColor(Color.WHITE);
        etUrl.setTextSize(12);
        etUrl.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        apiPanel.addView(etUrl);

        etModel = new EditText(this);
        etModel.setHint("Model");
        etModel.setText(sp.getString(PREF_MODEL, DEFAULT_MODEL));
        etModel.setTextColor(Color.WHITE);
        etModel.setTextSize(12);
        apiPanel.addView(etModel);

        etKey = new EditText(this);
        etKey.setHint("API Key (saved securely)");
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
        btnTest.setText("Test");
        btnTest.setTextSize(12);
        btnTest.setOnClickListener(v -> testApi());
        apiBtns.addView(btnTest);

        Button btnClear = new Button(this);
        btnClear.setText("Clear");
        btnClear.setTextSize(12);
        btnClear.setOnClickListener(v -> {
            try { keyStore.remove(SECRET_KEY); } catch (Throwable ignored) {}
            etKey.setText("");
            updateStatus();
            toast("API key हटाइयो");
        });
        apiBtns.addView(btnClear);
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
        chatLog.setText(oldHist.isEmpty()
                ? "JARVIS: Ready. Type or tap 🎤\n\n"
                : oldHist + "\nJARVIS: Ready again.\n\n");
        scrollView.addView(chatLog);
        root.addView(scrollView);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, 0);

        input = new EditText(this);
        input.setHint("Type command…");
        input.setHintTextColor(Color.parseColor("#8B95B5"));
        input.setTextColor(Color.WHITE);
        input.setBackgroundColor(Color.parseColor("#141B3A"));
        input.setPadding(dp(10), dp(10), dp(10), dp(10));
        input.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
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

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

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
        if (key != null && !key.isEmpty()) {
            statusView.setText("🟢 ONLINE AI: " + sp.getString(PREF_MODEL, DEFAULT_MODEL));
            statusView.setTextColor(Color.parseColor("#4ADE80"));
        } else {
            statusView.setText("🟡 OFFLINE MODE (Local)");
            statusView.setTextColor(Color.parseColor("#FBBF24"));
        }
    }

    private void testApi() {
        saveApi();
        final String key = keyStore.get(SECRET_KEY);
        if (key == null || key.isEmpty()) { toast("Key हाल्नुहोस्"); return; }
        toast("Testing…");
        new Thread(() -> {
            String r;
            try {
                r = callChatApi(sp.getString(PREF_URL, DEFAULT_URL),
                        sp.getString(PREF_MODEL, DEFAULT_MODEL),
                        key, "Reply only: OK");
            } catch (Exception e) { r = "❌ " + e.getMessage(); }
            final String out = r;
            runOnUiThread(() -> toast(out.length() > 100 ? out.substring(0, 100) : out));
        }).start();
    }

    private void sendInput() {
        if (busy) { toast("जवाफ आउँदैछ…"); return; }
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        input.setText("");
        append("You: " + text);

        String local = processLocal(text);
        if (local != null) {
            append("JARVIS: " + local);
            speak(local);
            saveHistory();
            return;
        }

        final String key = keyStore.get(SECRET_KEY);
        if (key == null || key.isEmpty()) {
            String reply = "मैले बुझिनँ। 'help' type गर्नुहोस् वा 🔑 API बाट key हाल्नुहोस्।";
            append("JARVIS: " + reply);
            speak(reply);
            saveHistory();
            return;
        }

        busy = true;
        btnSend.setEnabled(false);
        append("JARVIS: सोच्दैछु… (Online AI)");
        new Thread(() -> {
            String result;
            try {
                result = callChatApi(sp.getString(PREF_URL, DEFAULT_URL),
                        sp.getString(PREF_MODEL, DEFAULT_MODEL), key, text);
            } catch (Exception e) {
                result = "API error: " + e.getMessage();
            }
            final String out = result;
            runOnUiThread(() -> {
                append("JARVIS: " + out);
                speak(out);
                saveHistory();
                busy = false;
                btnSend.setEnabled(true);
            });
        }).start();
    }

    private String callChatApi(String baseUrl, String model, String apiKey, String prompt) throws Exception {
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
        conn.setReadTimeout(30000);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Authorization", "Bearer " + apiKey);
        conn.setRequestProperty("Connection", "close");
        conn.setDoOutput(true);

        JSONObject body = new JSONObject();
        body.put("model", model);
        JSONArray msgs = new JSONArray();
        JSONObject sys = new JSONObject();
        sys.put("role", "system");
        sys.put("content", "You are JARVIS V3, concise Android assistant. Reply briefly.");
        msgs.put(sys);
        JSONObject user = new JSONObject();
        user.put("role", "user");
        user.put("content", prompt);
        msgs.put(user);
        body.put("messages", msgs);
        body.put("max_tokens", 300);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        int code = conn.getResponseCode();
        if (code != 200) {
            throw new Exception("HTTP " + code + ": " + truncate(readStream(conn.getErrorStream()), 120));
        }
        JSONObject json = new JSONObject(readStream(conn.getInputStream()));
        return json.getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").getString("content").trim();
    }

    private static String readStream(java.io.InputStream is) throws Exception {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    private static String truncate(String s, int n) {
        return s == null ? "" : (s.length() <= n ? s : s.substring(0, n) + "…");
    }

    private String processLocal(String raw) {
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("my name is ") || s.startsWith("mero naam ")) {
            String name = raw.trim().substring(s.startsWith("my name is ") ? 11 : 10).trim();
            if (!name.isEmpty()) {
                sp.edit().putString(KEY_NAME, name).apply();
                return "Nice to meet you, " + name + ".";
            }
        }
        if (s.contains("what is my name") || s.contains("mero naam ke") || s.contains("who am i")) {
            String n = sp.getString(KEY_NAME, null);
            return n == null ? "I don't know your name yet." : "You are " + n + ".";
        }
        if (s.startsWith("open ") || s.startsWith("khol ") || s.startsWith("launch ")) {
            int cut = s.startsWith("open ") ? 5 : s.startsWith("khol ") ? 5 : 7;
            String app = raw.trim().substring(cut).trim();
            return openApp(app) ? "Opening " + app + "." : "App '" + app + "' भेटिएन।";
        }
        if (s.contains("time") || s.contains("samaya")) {
            return "It's " + new SimpleDateFormat("h:mm a", Locale.getDefault()).format(new Date()) + ".";
        }
        if (s.contains("battery") || s.contains("charge")) {
            int p = batteryPercent();
            return p < 0 ? "Battery पढ्न सकिएन।" : "Battery at " + p + "%.";
        }
        if (s.contains("flashlight") || s.contains("torch") || s.contains("batti")) {
            boolean off = s.contains("off") || s.contains("band");
            return setTorch(!off) ? ("Flashlight " + (off ? "off." : "on.")) : "Flashlight भएन।";
        }
        if (s.contains("clear memory") || s.contains("forget")) {
            sp.edit().clear().apply();
            chatLog.setText("JARVIS: Memory cleared.\n\n");
            return "Memory cleared.";
        }
        if (s.equals("help") || s.contains("what can you do")) {
            return "Local: open apps, time, battery, torch, name. API key हालेपछि Online AI पनि चल्छ।";
        }
        return null;
    }

    private boolean openApp(String nameFragment) {
        try {
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            PackageManager pm = getPackageManager();
            List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
            String needle = nameFragment.toLowerCase(Locale.ROOT);
            for (ResolveInfo ri : apps) {
                CharSequence label = ri.loadLabel(pm);
                String pkg = ri.activityInfo.packageName;
                if ((label != null && label.toString().toLowerCase(Locale.ROOT).contains(needle))
                        || pkg.toLowerCase(Locale.ROOT).contains(needle)) {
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

    private int batteryPercent() {
        try {
            BatteryManager bm = (BatteryManager) getSystemService(Context.BATTERY_SERVICE);
            return bm == null ? -1 : bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        } catch (Throwable e) { return -1; }
    }

    private boolean setTorch(boolean on) {
        try {
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return false;
            String[] ids = cm.getCameraIdList();
            if (ids.length == 0) return false;
            cm.setTorchMode(ids[0], on);
            return true;
        } catch (Throwable e) { return false; }
    }

    private void append(String line) {
        chatLog.append(line + "\n\n");
        scrollView.post(() -> scrollView.fullScroll(View.FOCUS_DOWN));
    }

    private void saveHistory() {
        String h = chatLog.getText().toString();
        if (h.length() > 6000) h = h.substring(h.length() - 6000);
        sp.edit().putString(KEY_HIST, h).apply();
    }

    private void speak(String text) {
        if (ttsReady && tts != null) {
            try { tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jv3"); }
            catch (Throwable ignored) {}
        }
    }

        private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private void launchVoice() {
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toString());
            startActivityForResult(i, REQ_VOICE);
        } catch (Throwable e) { toast("Voice recognizer छैन।"); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_VOICE && res == RESULT_OK && data != null) {
            ArrayList<String> list = data.getStringArrayListExtra(
                    RecognizerIntent.EXTRA_RESULTS);
            if (list != null && !list.isEmpty()) {
                input.setText(list.get(0));
                sendInput();
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            try { tts.stop(); tts.shutdown(); } catch (Throwable ignored) {}
        }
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
            this.sp = ctx.getApplicationContext()
                    .getSharedPreferences("jarvis_secrets", Context.MODE_PRIVATE);
            try { ensureMasterKey(); } catch (Throwable ignored) {}
        }

        private void ensureMasterKey() {
            try {
                KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE);
                ks.load(null);
                if (ks.containsAlias(KEY_ALIAS)) return;
                KeyGenerator kg = KeyGenerator.getInstance(
                        KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
                kg.init(new KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build());
                kg.generateKey();
            } catch (Throwable ignored) {}
        }

        boolean put(String key, String plaintext) {
            if (plaintext == null || plaintext.isEmpty()) {
                sp.edit().remove(key).apply();
                return true;
            }
            try {
                SecretKey sk = getMasterKey();
                if (sk == null) {
                    sp.edit().putString(key, Base64.encodeToString(
                            plaintext.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP)).apply();
                    return true;
                }
                Cipher c = Cipher.getInstance(TRANSFORMATION);
                c.init(Cipher.ENCRYPT_MODE, sk);
                byte[] iv = c.getIV();
                byte[] ct = c.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
                byte[] combined = new byte[iv.length + ct.length];
                System.arraycopy(iv, 0, combined, 0, iv.length);
                System.arraycopy(ct, 0, combined, iv.length, ct.length);
                sp.edit().putString(key,
                        Base64.encodeToString(combined, Base64.NO_WRAP)).apply();
                return true;
            } catch (Throwable e) { return false; }
        }

        String get(String key) {
            String stored = sp.getString(key, null);
            if (stored == null) return null;
            try {
                byte[] combined = Base64.decode(stored, Base64.NO_WRAP);
                if (combined.length < GCM_IV_LENGTH + 16) {
                    return new String(combined, StandardCharsets.UTF_8);
                }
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
            try {
                KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE);
                ks.load(null);
                return (SecretKey) ks.getKey(KEY_ALIAS, null);
            } catch (Throwable e) { return null; }
        }
    }
}
       
