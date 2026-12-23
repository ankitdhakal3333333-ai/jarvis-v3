package com.jarvis.v3;

import android.app.AlertDialog;
import android.widget.EditText;
import android.widget.LinearLayout;
import org.json.JSONObject;

public class AgentAndCodeRouter {

    public static boolean handle(MainActivity act, String text, String low) {
        try {
            if (low.equals("code writer") || low.equals("codewriter")) {
                openCodeWriter(act); return true;
            }
            if (low.equals("editor") || low.equals("code editor")) {
                saveBuiltinEditor(act);
                PluginEngine.handleInput(act, "open plugin codeeditor", "open plugin codeeditor");
                return true;
            }
            if (low.startsWith("agent stop") || low.equals("stop agent")) {
                AgentEngine.stop();
                act.append("JARVIS: Agent रोकियो");
                return true;
            }
            if (low.startsWith("agent:") || low.startsWith("agent ")) {
                int c = text.indexOf(':');
                String goal = c > 0 ? text.substring(c + 1).trim() : text.substring(6).trim();
                if (!goal.isEmpty()) AgentEngine.start(act, goal);
                return true;
            }
            if (low.startsWith("file save:") || low.startsWith("code save:")) {
                int c = text.indexOf(':');
                String rest = c > 0 ? text.substring(c + 1).trim() : "";
                String name = rest, desc = rest;
                int sep = rest.indexOf('—');
                if (sep < 0) sep = rest.indexOf(" - ");
                if (sep > 0) {
                    name = rest.substring(0, sep).trim();
                    desc = rest.substring(sep + 1).trim();
                } else {
                    int sp = rest.indexOf(' ');
                    if (sp > 0) { name = rest.substring(0, sp).trim(); desc = rest.substring(sp + 1).trim(); }
                }
                if (!name.contains(".")) name += ".html";
                name = name.replaceAll("[^A-Za-z0-9._-]", "_");
                if (name.isEmpty() || desc.isEmpty()) {
                    act.append("JARVIS: format → file save: snake.html — snake game");
                } else {
                    generateAndSaveCode(act, name, desc);
                }
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static void openCodeWriter(final MainActivity act) {
        act.runOnUiThread(() -> {
            LinearLayout ll = new LinearLayout(act);
            ll.setOrientation(LinearLayout.VERTICAL);
            final EditText etName = new EditText(act);
            etName.setHint("Filename (e.g. snake.html / Main.java)");
            final EditText etDesc = new EditText(act);
            etDesc.setHint("कस्तो code बनाउने? (description)");
            ll.addView(etName); ll.addView(etDesc);
            new AlertDialog.Builder(act)
                    .setTitle("💻 JARVIS Code Writer")
                    .setView(ll)
                    .setPositiveButton("Generate & Save", (d, w) -> {
                        String n = etName.getText().toString().trim();
                        String desc = etDesc.getText().toString().trim();
                        if (!n.isEmpty() && !desc.isEmpty()) {
                            if (!n.contains(".")) n += ".html";
                            generateAndSaveCode(act, n, desc);
                        }
                    })
                    .setNegativeButton("Close", null)
                    .show();
        });
    }

    private static void generateAndSaveCode(MainActivity act, String filename, String desc) {
        String key = act.keyStore.get("api_key");
        if (key == null || key.isEmpty()) { act.append("JARVIS: AI key छैन"); return; }
        act.append("JARVIS: code लेख्दैछु → " + filename);
        String prompt = "Write complete code for: " + desc + "\nFilename: " + filename
                + "\nReply ONLY raw code, no markdown fences.";
        new Thread(() -> {
            String res;
            try {
                res = act.callChatApi(act.sp.getString("api_url", "https://api.groq.com/openai/v1"),
                        act.sp.getString("api_model", "openai/gpt-oss-20b"), key, prompt);
            } catch (Exception e) { res = "API error: " + e.getMessage(); }
            final String out = res;
            act.runOnUiThread(() -> {
                String code = stripFences(out);
                boolean ok = CodeFileManager.save(act, filename, code);
                act.append(ok ? ("✅ Saved → " + filename) : "Save failed");
                act.append("Path: " + CodeFileManager.dirPath(act) + "/" + filename);
                act.speak(ok ? "File saved" : "Save failed");
                act.saveHistory();
            });
        }).start();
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

    private static void saveBuiltinEditor(MainActivity act) {
        try {
            java.io.InputStream is = act.getAssets().open("code_editor.html");
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096]; int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            is.close();
            String html = new String(bos.toByteArray(), "UTF-8");
            JSONObject obj;
            try { obj = new JSONObject(act.sp.getString("ui_plugins", "{}")); }
            catch (Throwable t) { obj = new JSONObject(); }
            obj.put("codeeditor", html);
            act.sp.edit().putString("ui_plugins", obj.toString()).apply();
        } catch (Throwable ignored) {}
    }
}
