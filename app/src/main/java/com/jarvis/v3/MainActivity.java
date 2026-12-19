package com.jarvis.v3;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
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
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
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
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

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
    private static final String SECRET_GH = "gh_token";
    private static final String PREF_URL = "api_url";
    private static final String PREF_MODEL = "api_model";
    private static final String PREF_REPO = "gh_repo";
    private static final String DEFAULT_URL = "https://api.groq.com/openai/v1";
    private static final String DEFAULT_MODEL = "llama-3.1-8b-instant";

    private TextView chatLog, statusView;
    private EditText input, etKey, etUrl, etModel, etRepo, etGhToken;
    private ScrollView scrollView;
    private LinearLayout apiPanel;
    private Button btnSend;
    private TextToSpeech tts;
    private boolean ttsReady = false, busy = false, apiPanelVisible = false;
    private SharedPreferences sp;
    private SecureKeyStore keyStore;
    private BroadcastReceiver installReceiver;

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

    // ---------- SELF-UPDATER INSTALL RECEIVER ----------
    private void registerInstallReceiver() {
        installReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS,
                        PackageInstaller.STATUS_FAILURE);
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (confirm != null) startActivity(confirm);
                } else if (status == PackageInstaller.STATUS_SUCCESS) {
                    toast("APK install भयो ✅");
                } else {
                    String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                    toast("Install status: " + status + " " + msg);
                }
            }
        };
        IntentFilter f = new IntentFilter("com.jarvis.v3.INSTALL_RESULT");
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(installReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(installReceiver, f);
        }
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
        title.setText("JARVIS V3 • AI SELF-CODE");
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

        etRepo = new EditText(this);
        etRepo.setHint("GitHub Repo (owner/jarvis-v3)");
        etRepo.setText(sp.getString(PREF_REPO, ""));
        etRepo.setTextColor(Color.WHITE);
        etRepo.setTextSize(12);
        apiPanel.addView(etRepo);

        etGhToken = new EditText(this);
        etGhToken.setHint("GitHub PAT (repo + workflow)");
        etGhToken.setTextColor(Color.WHITE);
        etGhToken.setTextSize(12);
        etGhToken.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        apiPanel.addView(etGhToken);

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

        Button btnUpdate = new Button(this);
        btnUpdate.setText("Update APK");
        btnUpdate.setTextSize(12);
        btnUpdate.setOnClickListener(v -> {
            saveApi();
            checkAndInstallLatestApk();
        });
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
        chatLog.setText(oldHist.isEmpty()
                ? "JARVIS: Ready. Type or tap 🎤\n"
                : oldHist + "\nJARVIS: Ready again.\n\n");
        scrollView.addView(chatLog);
        root.addView(scrollView);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, 0);

        input = new EditText(this);
        input.setHint("Command / AI लाई भन्नुहोस्…");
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

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void initTts() {
        try {
            tts = new TextToSpeech(this, status -> {
                if (status == TextToSpeech.SUCCESS && tts != null) {
                    ttsReady = true;
                    try {
                        int res = tts.setLanguage(new Locale("ne", "NP"));
                        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                            tts.setLanguage(Locale.US);
                        }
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
        String repo = etRepo.getText().toString().trim();
        String gh = etGhToken.getText().toString().trim();

        if (url.isEmpty()) url = DEFAULT_URL;
        if (model.isEmpty()) model = DEFAULT_MODEL;
        sp.edit().putString(PREF_URL, url)
                .putString(PREF_MODEL, model)
                .putString(PREF_REPO, repo).apply();
        if (!key.isEmpty()) keyStore.put(SECRET_KEY, key);
        if (!gh.isEmpty()) keyStore.put(SECRET_GH, gh);

        updateStatus();
        toast("Saved ✅");
    }

    private void updateStatus() {
        String key = null;
        try { key = keyStore.get(SECRET_KEY); } catch (Throwable ignored) {}
        String repo = sp.getString(PREF_REPO, "");
        boolean online = key != null && !key.isEmpty();
        statusView.setText((online ? "🟢 AI Ready" : "🟡 Offline")
                + " | Model: " + sp.getString(PREF_MODEL, DEFAULT_MODEL)
                + (repo.isEmpty() ? "" : " | Repo: " + repo));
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
                        sp.getString(PREF_MODEL, DEFAULT_MODEL),
                        key, "Reply only: OK");
            } catch (Exception e) { r = "❌ " + e.getMessage(); }
            final String out = r;
            runOnUiThread(() -> toast(out.length() > 100 ? out.substring(0, 100) : out));
        }).start();
    }

    // ---------- SEND / AI SELF-CODING ----------
    private void sendInput() {
        if (busy) { toast("जवाफ आउँदैछ…"); return; }
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        input.setText("");
        append("You: " + text);

        // Direct APK update command (No manual rebuild)
        String low = text.toLowerCase(Locale.ROOT);
        if (low.equals("update apk") || low.equals("apk update") || low.contains("नयाँ apk")) {
            checkAndInstallLatestApk();
            saveHistory();
            return;
        }

        String local = processLocal(text);
        if (local != null) {
            append("JARVIS: " + local);
            speak(local);
            saveHistory();
            return;
        }

        final String key = keyStore.get(SECRET_KEY);
        if (key == null || key.isEmpty()) {
            String reply = "AI key छैन। ⚙️ मा key हाल्नुहोस् वा 'update apk' भन्नुहोस्।";
            append("JARVIS: " + reply);
            speak(reply);
            saveHistory();
            return;
        }

        busy = true;
        btnSend.setEnabled(false);
        append("JARVIS: सोच्दैछु…");
        new Thread(() -> {
            String result;
            try {
                result = callChatApi(sp.getString(PREF_URL, DEFAULT_URL),
                        sp.getString(PREF_MODEL, DEFAULT_MODEL), key, text);
            } catch (Exception e) {
                result = "API error: " + e.getMessage();
            }
            final String out = result;
            runOnUiThread(() -> handleAiResponse(out));
        }).start();
    }

    private void handleAiResponse(String out) {
        try {
            if (out != null && out.contains("[RUN]")) {
                String script = out.substring(out.indexOf("[RUN]") + 5).trim();
                append("JARVIS: ⚡ AI Script चलाउँदैछु…");
                executeAiScript(script);
            } else if (out != null && out.contains("[GITHUB]")) {
                String payload = out.substring(out.indexOf("[GITHUB]") + 8).trim();
                // format: path ||| commit_msg ||| file_content
                String[] parts = payload.split("\\|\\|\\|", 3);
                if (parts.length == 3) {
                    append("JARVIS: GitHub मा code update गर्दैछु…");
                    new Thread(() -> pushGithubUpdate(parts[0].trim(), parts[1].trim(), parts[2])).start();
                } else {
                    append("JARVIS: " + out);
                }
            } else {
                append("JARVIS: " + out);
                speak(out);
            }
        } catch (Throwable t) {
            append("JARVIS: error: " + t);
        }
        saveHistory();
        busy = false;
        btnSend.setEnabled(true);
    }

    // ---------- AI RUNTIME SCRIPT ENGINE (ZERO WEBVIEW, LOW RAM) ----------
    private void executeAiScript(String script) {
        String[] steps = script.split("[;\\n]+");
        StringBuilder done = new StringBuilder();
        for (String raw : steps) {
            String step = raw.trim();
            if (step.isEmpty()) continue;
            String low = step.toLowerCase(Locale.ROOT);
            if (low.startsWith("open:")) {
                String app = step.substring(5).trim();
                boolean ok = openApp(app);
                done.append(ok ? "Opened " + app + ". " : app + " भेटिएन. ");
            } else if (low.startsWith("say:")) {
                String msg = step.substring(4).trim();
                append("JARVIS: " + msg);
                speak(msg);
            } else if (low.startsWith("torch:")) {
                boolean on = step.substring(6).trim().equalsIgnoreCase("on");
                setTorch(on);
                done.append("Torch ").append(on ? "ON. " : "OFF. ");
            } else if (low.equals("battery")) {
                done.append("Battery ").append(batteryPercent()).append("%. ");
            } else if (low.equals("time")) {
                done.append("Time ").append(new SimpleDateFormat("h:mm a", Locale.getDefault()).format(new Date())).append(". ");
            } else if (low.startsWith("search:")) {
                String q = step.substring(7).trim();
                openUrl("https://www.google.com/search?q=" + Uri.encode(q));
                done.append("Searched: ").append(q).append(". ");
            } else if (low.startsWith("url:")) {
                openUrl(step.substring(4).trim());
                done.append("Opened URL. ");
            } else if (low.startsWith("settings:")) {
                openSystemSettings(step.substring(9).trim());
                done.append("Opened ").append(step.substring(9).trim()).append(" settings. ");
            }
        }
        if (done.length() > 0) {
            append("JARVIS: " + done.toString().trim());
            speak(done.toString());
        }
    }

    // ---------- GITHUB SELF-UPDATER (AI CODE COMMIT + APK FETCH/INSTALL) ----------
    private void pushGithubUpdate(String path, String commitMsg, String content) {
        try {
            String repo = sp.getString(PREF_REPO, "");
            String token = keyStore.get(SECRET_GH);
            if (repo.isEmpty() || token == null || token.isEmpty()) {
                runOnUiThread(() -> append("JARVIS: ⚙️ मा GitHub Repo/PAT हाल्नुहोस्।"));
                return;
            }

            String api = "https://api.github.com/repos/" + repo + "/contents/" + path;
            String sha = null;
            HttpURLConnection get = (HttpURLConnection) new URL(api).openConnection();
            get.setRequestProperty("Authorization", "Bearer " + token);
            get.setRequestProperty("User-Agent", "JarvisV3");
            if (get.getResponseCode() == 200) {
                JSONObject existing = new JSONObject(readStream(get.getInputStream()));
                sha = existing.optString("sha", null);
            }

            JSONObject body = new JSONObject();
            body.put("message", commitMsg);
            body.put("content", Base64.encodeToString(content.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
            if (sha != null && !sha.isEmpty()) body.put("sha", sha);

            HttpURLConnection put = (HttpURLConnection) new URL(api).openConnection();
            put.setRequestMethod("PUT");
            put.setRequestProperty("Authorization", "Bearer " + token);
            put.setRequestProperty("Content-Type", "application/json");
            put.setRequestProperty("User-Agent", "JarvisV3");
            put.setDoOutput(true);
                    try (OutputStream os = put.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        int code = put.getResponseCode();
        final String msg = (code == 200 || code == 201)
                ? "✅ GitHub मा commit भयो → Actions ले APK build गर्दैछ!"
                : "GitHub error HTTP " + code;
        runOnUiThread(() -> {
            append("JARVIS: " + msg);
            speak(msg);
        });
    } catch (Exception e) {
        runOnUiThread(() -> append("JARVIS: GitHub error: " + e.getMessage()));
    }
}

private void checkAndInstallLatestApk() {
    final String repo = sp.getString(PREF_REPO, "");
    final String token = keyStore.get(SECRET_GH);
    if (repo.isEmpty() || token == null || token.isEmpty()) {
        toast("⚙️ मा GitHub Repo र PAT हाल्नुहोस्");
        return;
    }
    append("JARVIS: GitHub बाट नयाँ APK खोज्दैछु…");
    new Thread(() -> {
        try {
            String url = "https://api.github.com/repos/" + repo + "/actions/artifacts?per_page=10";
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestProperty("Authorization", "Bearer " + token);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "JarvisV3");
            if (conn.getResponseCode() != 200) {
                throw new Exception("Artifacts API HTTP " + conn.getResponseCode());
            }
            JSONObject json = new JSONObject(readStream(conn.getInputStream()));
            JSONArray arr = json.getJSONArray("artifacts");
            JSONObject target = null;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject a = arr.getJSONObject(i);
                String name = a.optString("name", "");
                if ((name.contains("jarvis") || name.contains("apk")) && !a.optBoolean("expired", false)) {
                    target = a;
                    break;
                }
            }
            if (target == null) throw new Exception("कुनै APK artifact भेटिएन");

            String downloadUrl = target.getString("archive_download_url");
            HttpURLConnection dl = (HttpURLConnection) new URL(downloadUrl).openConnection();
            dl.setRequestProperty("Authorization", "Bearer " + token);
            dl.setRequestProperty("User-Agent", "JarvisV3");
            dl.setInstanceFollowRedirects(true);

            byte[] apkBytes = extractApkFromZip(dl.getInputStream());
            if (apkBytes == null || apkBytes.length < 10000) {
                throw new Exception("APK निकाल्न सकिएन (सानो/खाली)");
            }

            runOnUiThread(() -> append("JARVIS: APK डाउनलोड भयो (" + (apkBytes.length / 1024) + " KB) → Installer खोल्दैछु…"));
            installApkBytes(apkBytes);
        } catch (Exception e) {
            final String err = "APK update error: " + e.getMessage();
            runOnUiThread(() -> {
                append("JARVIS: " + err);
                speak(err);
            });
        }
    }).start();
}
    private byte[] extractApkFromZip(InputStream zipIn) throws Exception {
    try (ZipInputStream zis = new ZipInputStream(zipIn)) {
        ZipEntry ze;
        while ((ze = zis.getNextEntry()) != null) {
            if (ze.getName().toLowerCase(Locale.ROOT).endsWith(".apk")) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = zis.read(buf)) > 0) bos.write(buf, 0, n);
                return bos.toByteArray();
            }
        }
    }
    return null;
}

private void installApkBytes(byte[] apkBytes) {
    try {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            toast("Settings मा 'Install unknown apps' Allow गर्नुहोस्");
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
            return;
        }
        PackageInstaller pi = getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        int sessionId = pi.createSession(params);
        PackageInstaller.Session session = pi.openSession(sessionId);
        try (OutputStream out = session.openWrite("jarvis.apk", 0, apkBytes.length)) {
            out.write(apkBytes);
            session.fsync(out);
        }
        Intent resultIntent = new Intent("com.jarvis.v3.INSTALL_RESULT");
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        PendingIntent piIntent = PendingIntent.getBroadcast(this, sessionId,
                resultIntent, flags);
        session.commit(piIntent.getIntentSender());
        session.close();
    } catch (Exception e) {
        toast("Install error: " + e.getMessage());
    }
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
    conn.setConnectTimeout(10000);
    conn.setReadTimeout(20000);
    conn.setRequestProperty("Content-Type", "application/json");
    conn.setRequestProperty("Authorization", "Bearer " + apiKey);
    conn.setRequestProperty("Connection", "close");
    conn.setDoOutput(true);

    JSONObject body = new JSONObject();
    body.put("model", model);
    JSONArray msgs = new JSONArray();
    JSONObject sys = new JSONObject();
    sys.put("role", "system");
    sys.put("content",
            "You are JARVIS V3, concise Android AI. Reply briefly (1-2 sentences). "
            + "For phone automation, reply ONLY starting with [RUN] followed by semicolon-separated steps: "
            + "open:youtube; torch:on; say:Hello; battery; time; search:query; url:https://...; settings:wifi. "
            + "If user asks to update code/file on GitHub, reply ONLY: [GITHUB] path ||| commit_message ||| file_content. "
            + "No markdown fences.");
    msgs.put(sys);
    JSONObject user = new JSONObject();
    user.put("role", "user");
    user.put("content", prompt);
    msgs.put(user);
    body.put("messages", msgs);
    body.put("max_tokens", 150);
    body.put("reasoning_effort", "minimal");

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

private static String readStream(InputStream is) throws Exception {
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
