package com.limelight.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.util.TypedValue;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.binding.input.touch.GesturePreset;
import com.limelight.preferences.PreferenceConfiguration;

/**
 * MoonlightPlus: in-stream quick settings (opened from the ⚙ key of the key bar).
 * Values are saved to the app preferences and applied immediately through the listener.
 * The full settings can't be opened over the stream: most of them only apply to a new session.
 */
public class QuickSettingsDialog {
    public interface Listener {
        void onQuickSettingsChanged();
    }

    private final Activity activity;
    private final SharedPreferences prefs;
    private final Listener listener;
    private final LinearLayout content;

    public static void show(Activity activity, Listener listener) {
        new QuickSettingsDialog(activity, listener).build();
    }

    private QuickSettingsDialog(Activity activity, Listener listener) {
        this.activity = activity;
        this.prefs = PreferenceManager.getDefaultSharedPreferences(activity);
        this.listener = listener;
        this.content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        content.setPadding(pad, dp(8), pad, dp(8));
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, activity.getResources().getDisplayMetrics());
    }

    private void build() {
        // Switching to or from "fit" needs a new session (different cursor handling)
        if (!PreferenceConfiguration.DISPLAY_MODE_FIT.equals(prefs.getString(
                PreferenceConfiguration.DISPLAY_MODE_PREF_STRING, PreferenceConfiguration.DEFAULT_DISPLAY_MODE))) {
            addList(R.string.title_display_mode_list, PreferenceConfiguration.DISPLAY_MODE_PREF_STRING,
                    R.array.live_display_mode_names, R.array.live_display_mode_values,
                    PreferenceConfiguration.DEFAULT_DISPLAY_MODE);
        }
        addCheck(R.string.title_checkbox_zoom_haptic, PreferenceConfiguration.ZOOM_HAPTIC_PREF_STRING, true);
        addList(R.string.title_gesture_preset, PreferenceConfiguration.GESTURE_PRESET_PREF_STRING,
                R.array.gesture_preset_names, R.array.gesture_preset_values, GesturePreset.DEFAULT_PRESET);
        addSeek(R.string.title_trackpad_sensitivity, PreferenceConfiguration.TRACKPAD_SENSITIVITY_PREF_STRING,
                25, 300, 5, PreferenceConfiguration.DEFAULT_TRACKPAD_SENSITIVITY);
        addSeek(R.string.title_trackpad_acceleration, PreferenceConfiguration.TRACKPAD_ACCELERATION_PREF_STRING,
                0, 100, 5, PreferenceConfiguration.DEFAULT_TRACKPAD_ACCELERATION);
        addCheck(R.string.title_checkbox_defer_tap, PreferenceConfiguration.DEFER_TAP_PREF_STRING, true);
        addSeek(R.string.title_defer_tap_delay, PreferenceConfiguration.DEFER_TAP_DELAY_PREF_STRING,
                150, 600, 25, PreferenceConfiguration.DEFAULT_DEFER_TAP_DELAY, " ms");
        addSeek(R.string.title_zoom_compensation, PreferenceConfiguration.ZOOM_COMPENSATION_PREF_STRING,
                0, 100, 5, PreferenceConfiguration.DEFAULT_ZOOM_COMPENSATION);
        addList(R.string.title_cursor_follow, PreferenceConfiguration.CURSOR_FOLLOW_PREF_STRING,
                R.array.cursor_follow_names, R.array.cursor_follow_values, PreferenceConfiguration.CURSOR_FOLLOW_ZONE);
        addSeek(R.string.title_center_zone, PreferenceConfiguration.CENTER_ZONE_PREF_STRING,
                0, 95, 5, PreferenceConfiguration.DEFAULT_CENTER_ZONE);
        addCheck(R.string.title_checkbox_local_cursor, PreferenceConfiguration.LOCAL_CURSOR_PREF_STRING, true);
        addList(R.string.title_local_cursor_style, PreferenceConfiguration.LOCAL_CURSOR_STYLE_PREF_STRING,
                R.array.local_cursor_style_names, R.array.local_cursor_style_values, "dot");
        addCheck(R.string.title_checkbox_fullscreen, PreferenceConfiguration.FULLSCREEN_PREF_STRING, true);
        addList(R.string.title_host_keyboard_layout, PreferenceConfiguration.HOST_KEYBOARD_LAYOUT_PREF_STRING,
                R.array.host_keyboard_layout_names, R.array.host_keyboard_layout_values, "qwerty");
        addSeek(R.string.title_key_bar_size, PreferenceConfiguration.KEY_BAR_SIZE_PREF_STRING,
                60, 200, 10, PreferenceConfiguration.DEFAULT_KEY_BAR_SIZE);
        addList(R.string.title_key_bar_rows, PreferenceConfiguration.KEY_BAR_ROWS_PREF_STRING,
                R.array.key_bar_rows_names, R.array.key_bar_rows_values, PreferenceConfiguration.DEFAULT_KEY_BAR_ROWS);
        addCheck(R.string.title_checkbox_background_stream, PreferenceConfiguration.BACKGROUND_STREAM_PREF_STRING, true);
        addSeek(R.string.title_background_timeout, PreferenceConfiguration.BACKGROUND_TIMEOUT_PREF_STRING,
                1, 60, 1, PreferenceConfiguration.DEFAULT_BACKGROUND_TIMEOUT, " min");
        addCheck(R.string.title_checkbox_background_audio, PreferenceConfiguration.BACKGROUND_AUDIO_PREF_STRING, false);

        TextView note = new TextView(activity);
        note.setText(R.string.quick_settings_note);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        note.setPadding(0, dp(12), 0, 0);
        content.addView(note);

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);

        new AlertDialog.Builder(activity)
                .setTitle(R.string.quick_settings_title)
                .setView(scroll)
                .setPositiveButton(R.string.quick_settings_close, null)
                .show();
    }

    private TextView addLabel() {
        TextView label = new TextView(activity);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        label.setPadding(0, dp(12), 0, dp(2));
        content.addView(label);
        return label;
    }

    private void addSeek(int titleRes, String key, int min, int max, int step, int def) {
        addSeek(titleRes, key, min, max, step, def, " %");
    }

    private void addSeek(final int titleRes, final String key, final int min, int max, final int step, int def,
                         final String suffix) {
        final TextView label = addLabel();
        final String title = activity.getString(titleRes);
        int value = prefs.getInt(key, def);
        label.setText(title + " : " + value + suffix);

        SeekBar seek = new SeekBar(activity);
        seek.setMax((max - min) / step);
        seek.setProgress((Math.max(min, Math.min(value, max)) - min) / step);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                label.setText(title + " : " + (min + progress * step) + suffix);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                prefs.edit().putInt(key, min + seekBar.getProgress() * step).apply();
                listener.onQuickSettingsChanged();
            }
        });
        content.addView(seek);
    }

    private void addCheck(int titleRes, final String key, boolean def) {
        android.widget.CheckBox box = new android.widget.CheckBox(activity);
        box.setText(titleRes);
        box.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        box.setChecked(prefs.getBoolean(key, def));
        box.setPadding(box.getPaddingLeft(), dp(8), 0, dp(8));
        box.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                prefs.edit().putBoolean(key, isChecked).apply();
                listener.onQuickSettingsChanged();
            }
        });
        content.addView(box);
    }

    private void addList(int titleRes, final String key, int namesRes, int valuesRes, String def) {
        addLabel().setText(titleRes);
        final String[] values = activity.getResources().getStringArray(valuesRes);
        String[] names = activity.getResources().getStringArray(namesRes);

        Spinner spinner = new Spinner(activity);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);

        String current = prefs.getString(key, def);
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(current)) {
                spinner.setSelection(i, false);
            }
        }
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            private boolean first = true;

            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (first) {
                    // Initial selection callback
                    first = false;
                    return;
                }
                prefs.edit().putString(key, values[position]).apply();
                listener.onQuickSettingsChanged();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        content.addView(spinner);
    }
}
