package com.visionpartage.app;

import android.content.Context;

final class ControlAuth {
    private ControlAuth() {}

    static String requiredPassword(Context context) {
        return context.getString(R.string.control_pin);
    }
}
