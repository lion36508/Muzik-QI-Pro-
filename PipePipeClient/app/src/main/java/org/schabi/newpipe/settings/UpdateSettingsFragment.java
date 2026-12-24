package org.schabi.newpipe.settings;

import android.os.Bundle;
import android.widget.Toast;

import androidx.preference.Preference;

import org.schabi.newpipe.BuildConfig;
import org.schabi.newpipe.NewVersionWorker;
import org.schabi.newpipe.R;

public class UpdateSettingsFragment extends BasePreferenceFragment {
    private final Preference.OnPreferenceChangeListener updatePreferenceChange
            = (preference, checkForUpdates) -> {
        defaultPreferences.edit()
                .putBoolean(getString(R.string.update_app_key), (boolean) checkForUpdates).apply();

        if ((boolean) checkForUpdates) {
            NewVersionWorker.enqueueNewVersionCheckingWork(requireContext(), true);
        }
        return true;
    };

    private final Preference.OnPreferenceClickListener manualUpdateClick
            = preference -> {
        Toast.makeText(getContext(), R.string.checking_updates_toast, Toast.LENGTH_SHORT).show();
        NewVersionWorker.enqueueNewVersionCheckingWork(requireContext(), true);
        return true;
    };

    @Override
    public void onCreatePreferences(final Bundle savedInstanceState, final String rootKey) {
        addPreferencesFromResourceRegistry();

        final Preference debugNotice = findPreference("update_debug_notice");
        if (BuildConfig.BUILD_TYPE.equals("release")) {
            if (debugNotice != null) {
                getPreferenceScreen().removePreference(debugNotice);
            }
            findPreference(getString(R.string.update_app_key))
                    .setOnPreferenceChangeListener(updatePreferenceChange);
            findPreference(getString(R.string.manual_update_key))
                    .setOnPreferenceClickListener(manualUpdateClick);
        } else {
            removePreferenceIfPresent(getString(R.string.update_app_key));
            removePreferenceIfPresent(getString(R.string.show_prerelease_key));
            removePreferenceIfPresent(getString(R.string.manual_update_key));
        }
    }

    private void removePreferenceIfPresent(final String key) {
        final Preference preference = findPreference(key);
        if (preference != null) {
            getPreferenceScreen().removePreference(preference);
        }
    }
}
