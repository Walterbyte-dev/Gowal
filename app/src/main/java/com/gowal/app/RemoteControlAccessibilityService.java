package com.gowal.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.os.Handler;
import android.os.Bundle;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;

import org.json.JSONObject;

public class RemoteControlAccessibilityService extends AccessibilityService {
    private static volatile RemoteControlAccessibilityService activeService;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        activeService = this;
    }

    @Override
    public void onAccessibilityEvent(android.view.accessibility.AccessibilityEvent event) {}

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        if (activeService == this) activeService = null;
        super.onDestroy();
    }

    static void performRemoteAction(JSONObject command) {
        RemoteControlAccessibilityService service = activeService;
        if (service == null) return;
        new Handler(Looper.getMainLooper()).post(() ->
            service.performRemoteActionOnMainThread(command));
    }

    private void performRemoteActionOnMainThread(JSONObject command) {
        if (activeService != this || isSensitiveWindow()) return;

        String type = command.optString("type");
        if ("text".equals(type)) {
            appendText(command.optString("value"));
            return;
        }
        if (!"tap".equals(type) && !"swipe".equals(type)) return;

        float startX = command.optDouble("x", -1) < 0
            ? -1 : (float) command.optDouble("x", -1);
        float startY = command.optDouble("y", -1) < 0
            ? -1 : (float) command.optDouble("y", -1);
        float endX = (float) command.optDouble("endX", startX);
        float endY = (float) command.optDouble("endY", startY);
        if (!unitCoordinate(startX) || !unitCoordinate(startY) ||
            !unitCoordinate(endX) || !unitCoordinate(endY)) return;

        WindowManager windowManager =
            (WindowManager) service.getSystemService(WINDOW_SERVICE);
        DisplayMetrics metrics = new DisplayMetrics();
        windowManager.getDefaultDisplay().getRealMetrics(metrics);
        float x1 = startX * metrics.widthPixels;
        float y1 = startY * metrics.heightPixels;
        float x2 = endX * metrics.widthPixels;
        float y2 = endY * metrics.heightPixels;
        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        long duration = "tap".equals(type)
            ? 80 : Math.max(100, Math.min(1000, command.optLong("duration", 350)));
        GestureDescription gesture = new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(path, 0, duration))
            .build();
        dispatchGesture(gesture, null, null);
    }

    private boolean appendText(String value) {
        if (value.isEmpty() || value.length() > 500 || isSensitiveWindow()) return false;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null) {
            root.recycle();
            return false;
        }
        try {
            if (!focused.isEditable() || focused.isPassword()) return false;
            CharSequence current = focused.getText();
            String existing = current == null ? "" : current.toString();
            int start = focused.getTextSelectionStart();
            int end = focused.getTextSelectionEnd();
            if (start < 0 || end < 0) start = end = existing.length();
            start = Math.min(start, existing.length());
            end = Math.min(Math.max(start, end), existing.length());
            String updated = existing.substring(0, start) + value + existing.substring(end);
            Bundle arguments = new Bundle();
            arguments.putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated);
            if (!focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) {
                return false;
            }
            Bundle selection = new Bundle();
            int cursor = start + value.length();
            selection.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor);
            selection.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor);
            focused.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection);
            return true;
        } finally {
            focused.recycle();
            root.recycle();
        }
    }

    private boolean isSensitiveWindow() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return true;
        CharSequence packageName = root.getPackageName();
        root.recycle();
        if (packageName == null) return true;
        String name = packageName.toString();
        return name.equals("com.android.systemui")
            || name.equals("com.android.permissioncontroller")
            || name.equals("com.google.android.permissioncontroller")
            || name.equals("com.android.packageinstaller")
            || name.equals("com.android.settings");
    }

    private static boolean unitCoordinate(float value) {
        return value >= 0 && value <= 1;
    }
}
