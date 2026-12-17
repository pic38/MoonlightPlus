package com.limelight.preferences;

import android.content.SharedPreferences;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.PreferenceManager;

import com.limelight.binding.input.touch.GesturePreset;

/**
 * MoonlightPlus: binds the gesture lists of the "Edit custom presets" screen to the custom
 * preset being edited. The gesture lists are not persisted themselves: each change is written
 * into the selected custom preset.
 */
public class GesturePresetEditor {
    private final PreferenceFragment fragment;
    private final SharedPreferences prefs;
    private final ListPreference slotPref;

    public static void bind(PreferenceFragment fragment) {
        if (fragment.findPreference("list_custom_slot") != null) {
            new GesturePresetEditor(fragment);
        }
    }

    private GesturePresetEditor(PreferenceFragment fragment) {
        this.fragment = fragment;
        this.prefs = PreferenceManager.getDefaultSharedPreferences(fragment.getActivity());
        this.slotPref = (ListPreference) fragment.findPreference("list_custom_slot");

        slotPref.setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
            @Override
            public boolean onPreferenceChange(Preference preference, Object newValue) {
                loadSlot((String) newValue);
                return true;
            }
        });

        ListPreference copyFrom = (ListPreference) fragment.findPreference("list_custom_copy_from");
        copyFrom.setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
            @Override
            public boolean onPreferenceChange(Preference preference, Object newValue) {
                GesturePreset.builtIn((String) newValue).save(prefs, currentSlot());
                loadSlot(currentSlot());
                return false; // one-shot action, nothing to store
            }
        });

        for (final String gesture : GesturePreset.ALL) {
            ListPreference p = gesturePref(gesture);
            if (p == null) {
                continue;
            }
            p.setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
                @Override
                public boolean onPreferenceChange(Preference preference, Object newValue) {
                    GesturePreset preset = GesturePreset.load(prefs, currentSlot());
                    preset.set(gesture, (String) newValue);
                    preset.save(prefs, currentSlot());
                    return true;
                }
            });
        }

        loadSlot(currentSlot());
    }

    private String currentSlot() {
        String slot = slotPref.getValue();
        return slot != null ? slot : "custom1";
    }

    private ListPreference gesturePref(String gesture) {
        return (ListPreference) fragment.findPreference("gesture_" + gesture);
    }

    private void loadSlot(String slot) {
        GesturePreset preset = GesturePreset.load(prefs, slot);
        for (String gesture : GesturePreset.ALL) {
            ListPreference p = gesturePref(gesture);
            if (p != null) {
                p.setValue(preset.get(gesture));
                // Refresh the "%s" summary
                p.setSummary("%s");
            }
        }
    }
}
