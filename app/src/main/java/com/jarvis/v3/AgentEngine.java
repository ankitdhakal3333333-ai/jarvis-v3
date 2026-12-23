package com.jarvis.v3;

import org.json.JSONObject;
import java.util.Locale;

public class AgentEngine {
    private static MainActivity host;
    private static volatile boolean running = false;
    private static final int MAX_STEPS = 15;
    public static boolean isRunning() { return running; }
    public static void stop() { running = false; }
    public static void start(MainActivity a, String goal) {
        host = a;
        if (running) { host.append("JARVIS: Agent चलिरहेको छ। 'agent stop' भन्नुहोस्।"); return; }
        if (!JarvisAccessibilityService.isReady()) {
            host.append("JARVIS: Settings → Accessibility → JARVIS V3 Allow गर्नुहोस्");
            host.speak("Accessibility permission चाहिन्छ");
            return;
        }
        running = true;
        host.append("JARVIS: 🤖 Agent सुरु → " + goal);
        host.speak("Agent started");
        new Thread(() -> loop(goal)).start();
    }
    private static void loop(String goal) {
        int step = 0; String hist = "";
        while (running && step < MAX_STEPS) {
            step++;
            JarvisAccessibilityService svc = JarvisAccessibilityService.get();
            if (svc == null) break;
            String screen = svc.dumpScreen();
            String prompt = "You control Android. Goal: " + goal
                    + "\nStep " + step + "/" + MAX_STEPS + "\nPast: " + hist
                    + "\nScreen:\n" + screen
                    + "\nReply ONLY ONE JSON no markdown:"
                    + "\n{\"action\":\"open_app\",\"app\":\"settings\"}"
                    + "\n{\"action\":\"tap\",\"text\":\"WiFi\"}"
                    + "\n{\"action\":\"type\",\"text\":\"hello\"}"
                    + "\n{\"action\":\"scroll\",\"dir\":\"down\"}"
                    + "\n{\"action\":\"back\"} or {\"action\":\"home\"}"
                    + "\n{\"action\":\"wait\",\"ms\":1500}"
                    + "\n{\"action\":\"done\",\"result\":\"...\"}";
            String ai;
            try {
                ai = host.callChatApi(host.sp.getString("api_url", "https://api.groq.com/openai/v1"),
                        host.sp.getString("api_model", "openai/gpt-oss-20b"),
                        host.keyStore.get("api_key"), prompt);
            } catch (Exception e) { finish("AI error: " + e.getMessage()); return; }
            JSONObject act = parse(ai);
            if (act == null) { hist += step + ":bad-json\n"; continue; }
            String action = act.optString("action", "").toLowerCase(Locale.ROOT);
            host.runOnUiThread(() -> host.append("Agent → " + action));
            boolean ok = run(svc, act);
            hist += step + ":" + action + "=" + (ok ? "ok" : "fail") + "\n";
            if (action.equals("done")) { finish(act.optString("result", "काम पूरा")); return; }
            sleep(1200);
        }
        finish("Max step — रोकियो");
    }
    private static void finish(String msg) {
        running = false;
        if (host != null) host.runOnUiThread(() -> {
            host.append("JARVIS: ✅ " + msg); host.speak(msg); host.saveHistory();
        });
    }
    private static JSONObject parse(String ai) {
        try { int s = ai.indexOf('{'), e = ai.lastIndexOf('}');
            return new JSONObject(ai.substring(s, e + 1)); } catch (Throwable t) { return null; }
    }
    private static boolean run(JarvisAccessibilityService svc, JSONObject act) {
        try {
            switch (act.optString("action", "").toLowerCase(Locale.ROOT)) {
                case "open_app": return host.openApp(act.optString("app", ""));
                case "tap": return svc.clickText(act.optString("text", ""));
                case "type": return svc.typeText(act.optString("text", ""));
                case "scroll": svc.scroll(!"up".equalsIgnoreCase(act.optString("dir", "down"))); return true;
                case "back": svc.back(); return true;
                case "home": svc.home(); return true;
                case "wait": sleep(act.optLong("ms", 1200)); return true;
                case "done": return true;
            }
        } catch (Throwable t) { return false; }
        return false;
    }
    private static void sleep(long ms) { try { Thread.sleep(ms); } catch (Throwable ignored) {} }
}
