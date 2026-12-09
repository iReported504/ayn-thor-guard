package com.thorguard.app;

import android.content.Context;
import android.content.res.Configuration;

import java.util.Locale;

/**
 * The app's language. It is asked once, on first start, and kept; it can be changed later from the
 * help screen. Until one is chosen the texts follow the console: Spanish if the console is in
 * Spanish, English otherwise. The choice applies to this app only: nothing changes in the system.
 */
final class Lang {
    static final String SPANISH = "es";
    static final String ENGLISH = "en";

    private static final String PREFS = "thorguard";
    private static final String KEY = "language";

    private Lang() {
    }

    /** The chosen language, or "" if none has been chosen yet. */
    static String chosen(Context c) {
        String l = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "");
        return SPANISH.equals(l) || ENGLISH.equals(l) ? l : "";
    }

    static void choose(Context c, String language) {
        if (SPANISH.equals(language) || ENGLISH.equals(language)) {
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, language).apply();
        }
    }

    /** The language the texts are in right now: the chosen one or, without a choice, the console's. */
    static String current(Context c) {
        String l = chosen(c);
        if (!l.isEmpty()) {
            return l;
        }
        Locale console = c.getResources().getConfiguration().getLocales().get(0);
        return SPANISH.equals(console.getLanguage()) ? SPANISH : ENGLISH;
    }

    /** What to override in a configuration so the texts come out in the chosen language; null if nothing. */
    static Configuration override(Context c) {
        String l = chosen(c);
        if (l.isEmpty()) {
            return null;
        }
        Configuration o = new Configuration();
        o.setLocale(new Locale(l));
        return o;
    }

    /**
     * A context whose texts are in the chosen language. For the service, the tile and the receivers,
     * which have no screen of their own. The activity overrides its own configuration instead, so
     * its sizes keep following the screen it is on.
     */
    static Context texts(Context c) {
        Configuration o = override(c);
        return o == null ? c : c.createConfigurationContext(o);
    }
}
