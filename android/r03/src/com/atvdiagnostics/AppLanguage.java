package com.atvdiagnostics;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.LocaleList;

/** App-only locale selection, including services on Android 12. */
final class AppLanguage {
    static final String SYSTEM = "system";
    static final String CHINESE = "zh-CN";
    static final String ENGLISH = "en";

    static String preference(Context context) {
        return context.getSharedPreferences("app_preferences", Context.MODE_PRIVATE)
            .getString("language", SYSTEM);
    }

    static void select(Context context, String language) {
        if (!SYSTEM.equals(language) && !CHINESE.equals(language) && !ENGLISH.equals(language))
            throw new IllegalArgumentException(language);
        context.getSharedPreferences("app_preferences", Context.MODE_PRIVATE)
            .edit().putString("language", language).apply();
    }

    static LocaleList locales(Context context) {
        String language = preference(context);
        return SYSTEM.equals(language) ? Resources.getSystem().getConfiguration().getLocales()
            : LocaleList.forLanguageTags(language);
    }

    static Context localized(Context context) {
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.setLocales(locales(context));
        return context.createConfigurationContext(configuration);
    }
}
