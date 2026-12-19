package com.winlator.cmod.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.TypedValue;

import androidx.preference.PreferenceManager;

import com.winlator.cmod.R;

public class ThemeManager {
    public static final String PREF_PROFILE = "theme_profile";
    public static final String PREF_DARK_MODE = "dark_mode";

    public static final class Profile {
        public final String id;
        public final String name;
        public final int lightStyle;
        public final int darkStyle;

        Profile(String id, String name, int lightStyle, int darkStyle) {
            this.id = id;
            this.name = name;
            this.lightStyle = lightStyle;
            this.darkStyle = darkStyle;
        }
    }

    private static final Profile[] PROFILES = {
        new Profile("Default", "Default", R.style.WL_Profile_Default_Light, R.style.WL_Profile_Default_Dark),
        new Profile("Ocean", "Ocean", R.style.WL_Profile_Ocean_Light, R.style.WL_Profile_Ocean_Dark),
        new Profile("Forest", "Forest", R.style.WL_Profile_Forest_Light, R.style.WL_Profile_Forest_Dark),
        new Profile("Sunset", "Sunset", R.style.WL_Profile_Sunset_Light, R.style.WL_Profile_Sunset_Dark),
        new Profile("Violet", "Violet", R.style.WL_Profile_Violet_Light, R.style.WL_Profile_Violet_Dark),
        new Profile("Rose", "Rose", R.style.WL_Profile_Rose_Light, R.style.WL_Profile_Rose_Dark),
        new Profile("Slate", "Slate", R.style.WL_Profile_Slate_Light, R.style.WL_Profile_Slate_Dark),
        new Profile("Midnight", "Midnight", R.style.WL_Profile_Midnight_Light, R.style.WL_Profile_Midnight_Dark),
        new Profile("Mono", "Monochrome", R.style.WL_Profile_Mono_Light, R.style.WL_Profile_Mono_Dark)
    };

    private ThemeManager() {}

    public static Profile[] getProfiles() {
        return PROFILES;
    }

    public static String[] getProfileNames() {
        String[] names = new String[PROFILES.length];
        for (int i = 0; i < PROFILES.length; i++) names[i] = PROFILES[i].name;
        return names;
    }

    public static int getSelectedIndex(Context context) {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        String id = preferences.getString(PREF_PROFILE, PROFILES[0].id);
        for (int i = 0; i < PROFILES.length; i++) {
            if (PROFILES[i].id.equals(id)) return i;
        }
        return 0;
    }

    public static void setSelectedIndex(Context context, int index) {
        if (index < 0 || index >= PROFILES.length) return;
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString(PREF_PROFILE, PROFILES[index].id).apply();
    }

    public static boolean isDarkMode(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_DARK_MODE, true);
    }

    public static void apply(Context context) {
        Profile profile = PROFILES[getSelectedIndex(context)];
        int style = isDarkMode(context) ? profile.darkStyle : profile.lightStyle;
        context.getTheme().applyStyle(style, true);
    }

    public static int color(Context context, int attr) {
        TypedValue value = new TypedValue();
        context.getTheme().resolveAttribute(attr, value, true);
        return value.data;
    }
}
