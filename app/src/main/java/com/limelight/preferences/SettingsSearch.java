package com.limelight.preferences;

import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceGroup;
import android.preference.PreferenceScreen;
import android.preference.TwoStatePreference;
import android.widget.ListAdapter;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * MoonlightPlus: search in the (nested) settings screens and open a result in place.
 */
public class SettingsSearch {
    public static class Result {
        public final Preference preference;
        public final List<PreferenceScreen> path; // screens to open to reach the preference
        public final String title;
        public final String location;

        Result(Preference preference, List<PreferenceScreen> path, String title, String location) {
            this.preference = preference;
            this.path = path;
            this.title = title;
            this.location = location;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    static String normalize(CharSequence s) {
        if (s == null) {
            return "";
        }
        String n = Normalizer.normalize(s.toString().toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}", "");
    }

    public static List<Result> search(PreferenceScreen root, String query) {
        List<Result> results = new ArrayList<>();
        String[] words = normalize(query).trim().split("\\s+");
        if (words.length == 0 || words[0].isEmpty()) {
            return results;
        }
        walk(root, new ArrayList<PreferenceScreen>(), "", words, results);
        return results;
    }

    private static void walk(PreferenceGroup group, List<PreferenceScreen> path, String location,
                             String[] words, List<Result> out) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference p = group.getPreference(i);
            String title = p.getTitle() != null ? p.getTitle().toString() : "";

            if (p instanceof PreferenceCategory) {
                // Categories only label their content
                walk((PreferenceGroup) p, path, location, words, out);
                continue;
            }

            if (!title.isEmpty() && matches(p, words, location)) {
                out.add(new Result(p, new ArrayList<>(path), title, location));
            }

            if (p instanceof PreferenceScreen) {
                List<PreferenceScreen> childPath = new ArrayList<>(path);
                childPath.add((PreferenceScreen) p);
                String childLocation = location.isEmpty() ? title : location + " › " + title;
                walk((PreferenceGroup) p, childPath, childLocation, words, out);
            }
        }
    }

    private static boolean matches(Preference p, String[] words, String location) {
        CharSequence summary = null;
        try {
            summary = p.getSummary();
        } catch (RuntimeException ignored) {
            // Some summaries format values and may fail before the preference is bound
        }
        String haystack = normalize(p.getTitle()) + " " + normalize(summary) + " " +
                normalize(p.getKey()) + " " + normalize(location);
        for (String w : words) {
            if (!haystack.contains(w)) {
                return false;
            }
        }
        return true;
    }

    /** Opens the screens leading to the result, then the result's own editor (except switches). */
    public static void open(PreferenceScreen root, Result result) {
        PreferenceScreen current = root;
        for (PreferenceScreen screen : result.path) {
            if (!clickIn(current, screen)) {
                return;
            }
            current = screen;
        }
        if (!(result.preference instanceof TwoStatePreference)) {
            clickIn(current, result.preference);
        }
    }

    private static boolean clickIn(PreferenceScreen screen, Preference target) {
        ListAdapter adapter = screen.getRootAdapter();
        for (int i = 0; i < adapter.getCount(); i++) {
            if (adapter.getItem(i) == target) {
                screen.onItemClick(null, null, i, 0);
                return true;
            }
        }
        return false;
    }
}
