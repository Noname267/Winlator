package com.winlator.cmod.core;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.preference.PreferenceManager;

import com.winlator.cmod.R;

public class PreloaderDialog {
    private final Activity activity;
    private Dialog dialog;

    public PreloaderDialog(Activity activity) {
        this.activity = activity;
    }

    private void create() {
        if (dialog != null) return;
        dialog = new Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setContentView(R.layout.preloader_dialog);

        Window window = dialog.getWindow();
        if (window != null) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
            window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
    }

    private void applyTheme() {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(activity);
        boolean isDarkMode = preferences.getBoolean("dark_mode", false);
        dialog.findViewById(R.id.LLContainer).setBackgroundResource(isDarkMode ? R.drawable.preloader_background_dark : R.drawable.preloader_background);
        ((TextView)dialog.findViewById(R.id.TextView)).setTextColor(isDarkMode ? Color.WHITE : activity.getResources().getColor(R.color.colorPrimaryDark));
    }

    public synchronized void show(int textResId) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        
        if (isShowing()) return;
        close();
        if (dialog == null) create();
        applyTheme();
        ((TextView)dialog.findViewById(R.id.TextView)).setText(textResId);
        dialog.show();
    }

    public void showOnUiThread(final int textResId) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        
        activity.runOnUiThread(() -> show(textResId));
    }

    public synchronized void close() {
        try {
            if (dialog != null) {
                dialog.dismiss();
            }
        }
        catch (Exception e) {}
    }

    public void closeOnUiThread() {
        activity.runOnUiThread(this::close);
    }

    public boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }
}
