package com.winlator.cmod.core;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Build;
import android.os.Environment;
import android.text.TextUtils;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.preference.PreferenceManager;

import com.winlator.cmod.R;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;

import java.io.File;

public class PreloaderDialog {
    private final Activity activity;
    private Dialog dialog;
    private Bitmap artworkBitmap;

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

        if (textResId == R.string.starting_up) {
            configureLaunchScreen(textResId);
        } else {
            configureStandardPreloader(textResId);
        }

        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            if (textResId == R.string.starting_up) applyImmersiveFullscreen(window);
        }
    }

    private void applyImmersiveFullscreen(Window window) {
        WindowCompat.setDecorFitsSystemWindows(window, false);
        WindowInsetsControllerCompat insetsController =
                new WindowInsetsControllerCompat(window, window.getDecorView());
        insetsController.hide(WindowInsetsCompat.Type.systemBars());
        insetsController.setSystemBarsBehavior(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);

        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(attrs);
        }
    }

    private void configureLaunchScreen(int textResId) {
        View root = dialog.findViewById(R.id.PreloaderRoot);
        View launchScrim = dialog.findViewById(R.id.LaunchScrim);
        View launchInfo = dialog.findViewById(R.id.LaunchInfo);
        View loadingPanel = dialog.findViewById(R.id.LLContainer);
        View launchProgress = dialog.findViewById(R.id.LaunchProgress);
        ImageView artworkView = dialog.findViewById(R.id.LaunchArtwork);
        TextView launchTitle = dialog.findViewById(R.id.LaunchTitle);
        TextView launchStatus = dialog.findViewById(R.id.LaunchStatus);

        root.setBackgroundColor(Color.BLACK);
        loadingPanel.setVisibility(View.GONE);
        launchInfo.setVisibility(View.VISIBLE);
        launchProgress.setVisibility(View.VISIBLE);

        launchTitle.setText(resolveLaunchTitle());
        launchStatus.setText(textResId);

        releaseArtwork();
        File userArtwork = getArtworkFile("Winlator/icons", ".user.png");
        File banner = getArtworkFile("Winlator/banners", ".png");
        File cover = getArtworkFile("Winlator/covers", ".png");
        File artwork = isUsableImageFile(userArtwork) ? userArtwork
                : isUsableImageFile(banner) ? banner : cover;
        if (isUsableImageFile(artwork)) artworkBitmap = decodeArtwork(artwork);

        boolean hasArtwork = artworkBitmap != null;
        if (hasArtwork) {
            artworkView.setImageBitmap(artworkBitmap);
            artworkView.setVisibility(View.VISIBLE);
        } else {
            artworkView.setImageDrawable(null);
            artworkView.setVisibility(View.GONE);
        }
        launchScrim.setVisibility(hasArtwork ? View.VISIBLE : View.GONE);
    }

    private void configureStandardPreloader(int textResId) {
        View root = dialog.findViewById(R.id.PreloaderRoot);
        View launchScrim = dialog.findViewById(R.id.LaunchScrim);
        View launchInfo = dialog.findViewById(R.id.LaunchInfo);
        View launchProgress = dialog.findViewById(R.id.LaunchProgress);
        View loadingPanel = dialog.findViewById(R.id.LLContainer);
        ImageView artworkView = dialog.findViewById(R.id.LaunchArtwork);

        releaseArtwork();
        artworkView.setImageDrawable(null);
        artworkView.setVisibility(View.GONE);
        launchScrim.setVisibility(View.GONE);
        launchInfo.setVisibility(View.GONE);
        launchProgress.setVisibility(View.GONE);
        loadingPanel.setVisibility(View.VISIBLE);
        root.setBackgroundColor(Color.TRANSPARENT);
        applyTheme();
        ((TextView)dialog.findViewById(R.id.TextView)).setText(textResId);
    }

    private String resolveLaunchTitle() {
        Intent intent = activity.getIntent();
        String title = intent != null ? intent.getStringExtra("shortcut_name") : null;
        String shortcutPath = intent != null ? intent.getStringExtra("shortcut_path") : null;

        if (TextUtils.isEmpty(title) && !TextUtils.isEmpty(shortcutPath)) {
            title = FileUtils.getBasename(shortcutPath);
        }

        if (TextUtils.isEmpty(title) && intent != null) {
            int containerId = intent.getIntExtra("container_id", 0);
            if (containerId > 0) {
                try {
                    Container container = new ContainerManager(activity).getContainerById(containerId);
                    if (container != null && !TextUtils.isEmpty(container.getName())) title = container.getName();
                } catch (Exception ignored) {}
            }
        }

        return TextUtils.isEmpty(title) ? activity.getString(R.string.app_name) : title;
    }

    private File getArtworkFile(String directory, String suffix) {
        Intent intent = activity.getIntent();
        String shortcutPath = intent != null ? intent.getStringExtra("shortcut_path") : null;
        if (TextUtils.isEmpty(shortcutPath)) return null;
        String baseName = FileUtils.getBasename(shortcutPath);
        if (TextUtils.isEmpty(baseName)) return null;
        return new File(new File(Environment.getExternalStorageDirectory(), directory), baseName + suffix);
    }

    private boolean isUsableImageFile(File file) {
        return file != null && file.isFile() && file.length() > 0;
    }

    private Bitmap decodeArtwork(File file) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            int targetWidth = Math.max(1, activity.getResources().getDisplayMetrics().widthPixels);
            int targetHeight = Math.max(1, activity.getResources().getDisplayMetrics().heightPixels);
            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= targetWidth
                    && bounds.outHeight / (sample * 2) >= targetHeight) {
                sample *= 2;
            }

            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public void showOnUiThread(final int textResId) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        activity.runOnUiThread(() -> show(textResId));
    }

    public synchronized void close() {
        try {
            if (dialog != null) {
                ImageView artworkView = dialog.findViewById(R.id.LaunchArtwork);
                if (artworkView != null) artworkView.setImageDrawable(null);
                dialog.dismiss();
            }
        } catch (Exception ignored) {}
        releaseArtwork();
    }

    private void releaseArtwork() {
        if (artworkBitmap != null) {
            try {
                if (!artworkBitmap.isRecycled()) artworkBitmap.recycle();
            } catch (Exception ignored) {}
            artworkBitmap = null;
        }
    }

    public void closeOnUiThread() {
        activity.runOnUiThread(this::close);
    }

    public boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }
}
