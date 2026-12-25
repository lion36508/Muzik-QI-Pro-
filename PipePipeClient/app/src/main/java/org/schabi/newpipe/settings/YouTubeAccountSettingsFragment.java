package org.schabi.newpipe.settings;

import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.Toast;
import org.schabi.newpipe.App;
import org.schabi.newpipe.R;
import org.schabi.newpipe.util.LoginSessions;
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper;

public class YouTubeAccountSettingsFragment extends BaseAccountSettingsFragment {

    @Override
    protected int getPreferenceResource() {
        return R.xml.account_settings_youtube;
    }

    @Override
    protected String getCookiesKey() {
        return getString(R.string.youtube_cookies_key);
    }

    @Override
    protected String getOverrideSwitchKey() {
        return getString(R.string.override_cookies_youtube_key);
    }

    @Override
    protected String getOverrideValueKey() {
        return getString(R.string.override_cookies_youtube_value_key);
    }

    @Override
    protected boolean shouldCheckOverrideKeys() {
        return false; // YouTube doesn't use override preferences
    }

    @Override
    protected void handleLoginResult(Intent data) {
        String cookies = data.getStringExtra("cookies");

        try {
            if (!YoutubeParsingHelper.hasAuthenticationCookies(cookies)) {
                throw new IllegalArgumentException("Missing YouTube authentication cookies");
            }
            defaultPreferences.edit()
                    .putString(getCookiesKey(), cookies)
                    .apply();
            onLoginSuccess();
        } catch (Exception e) {
            Toast.makeText(requireContext(), R.string.try_again, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void performLogout() {
        defaultPreferences.edit()
                .putString(getCookiesKey(), "")
                .apply();
        LoginSessions.onLogout(requireContext(), LoginSessions.youtube(requireContext()));
        onLogoutSuccess();
    }

    @Override
    protected void refreshAccountDependentState() {
        super.refreshAccountDependentState();
        App.reconcileYoutubePlayerClient(requireContext());
    }

    @Override
    public void onResume() {
        super.onResume();
        getPreferenceScreen().getSharedPreferences().registerOnSharedPreferenceChangeListener(this);
    }

    @Override
    public void onPause() {
        super.onPause();
        getPreferenceScreen().getSharedPreferences().unregisterOnSharedPreferenceChangeListener(this);
    }
}
