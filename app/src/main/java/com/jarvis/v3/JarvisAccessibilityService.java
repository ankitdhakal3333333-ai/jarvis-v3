package com.jarvis.v3;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

public class JarvisAccessibilityService extends AccessibilityService {
    private static volatile JarvisAccessibilityService inst;
    public static JarvisAccessibilityService get() { return inst; }
    public static boolean isReady() { return inst != null; }
    @Override public void onServiceConnected() { inst = this; }
    @Override public void onDestroy() { inst = null; super.onDestroy(); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}

    public String dumpScreen() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "";
        StringBuilder sb = new StringBuilder();
        collect(root, sb, 0);
        String out = sb.toString().trim();
        return out.length() > 3000 ? out.substring(0, 3000) : out;
    }
    private void collect(AccessibilityNodeInfo n, StringBuilder sb, int d) {
        if (n == null || d > 25) return;
        CharSequence t = n.getText();
        if (t != null && t.length() > 0) sb.append(t).append("\n");
        CharSequence c = n.getContentDescription();
        if (c != null && c.length() > 0) sb.append("[").append(c).append("]\n");
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), sb, d + 1);
    }
    public boolean clickText(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || text == null) return false;
        return findClick(root, text.toLowerCase());
    }
    private boolean findClick(AccessibilityNodeInfo n, String needle) {
        if (n == null) return false;
        String s = (n.getText() != null ? n.getText().toString() : "") + " "
                + (n.getContentDescription() != null ? n.getContentDescription().toString() : "");
        if (s.toLowerCase().contains(needle)) {
            AccessibilityNodeInfo cur = n;
            while (cur != null) {
                if (cur.isClickable()) {
                    cur.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    return true;
                }
                cur = cur.getParent();
            }
        }
        for (int i = 0; i < n.getChildCount(); i++)
            if (findClick(n.getChild(i), needle)) return true;
        return false;
    }
    public boolean typeText(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo f = findEditable(root);
        if (f == null) return false;
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
    }
    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo n) {
        if (n == null) return null;
        if (n.isEditable()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = findEditable(n.getChild(i));
            if (r != null) return r;
        }
        return null;
    }
    public void back() { performGlobalAction(GLOBAL_ACTION_BACK); }
    public void home() { performGlobalAction(GLOBAL_ACTION_HOME); }
    public void scroll(boolean down) {
        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        Path p = new Path();
        p.moveTo(w / 2f, down ? h * 0.75f : h * 0.25f);
        p.lineTo(w / 2f, down ? h * 0.25f : h * 0.75f);
        GestureDescription.StrokeDescription st = new GestureDescription.StrokeDescription(p, 0, 300);
        dispatchGesture(new GestureDescription.Builder().addStroke(st).build(), null, null);
    }
}
