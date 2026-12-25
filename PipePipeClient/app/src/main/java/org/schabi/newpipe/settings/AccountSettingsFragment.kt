package org.schabi.newpipe.settings

import android.os.Bundle
import android.widget.Toast
import androidx.preference.Preference
import org.schabi.newpipe.R
import org.schabi.newpipe.error.ChallengeCookies
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.plugin.PluginManager
import org.schabi.newpipe.util.LoginSessions

class AccountSettingsFragment : BasePreferenceFragment() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        addPreferencesFromResource(R.xml.account_settings)
        addPluginAccounts()
        findPreference<Preference>("clear_account_cookies")?.setOnPreferenceClickListener {
            LoginSessions.logoutAll(requireContext())
            ChallengeCookies.clear()
            Toast.makeText(requireContext(), R.string.account_cookies_cleared, Toast.LENGTH_SHORT).show()
            true
        }
    }

    private fun addPluginAccounts() {
        for (service in ServiceList.all()) {
            val manifest = PluginManager.getLoadedManifest(service.serviceId) ?: continue
            if (manifest.login == null) continue
            val preference = preferenceManager.createPreferenceScreen(preferenceManager.context).apply {
                key = "plugin_account_${manifest.pluginId}"
                title = manifest.name
                order = preferenceScreen.preferenceCount - 1
                isPersistent = false
                isIconSpaceReserved = false
                isSingleLineTitle = false
                fragment = PluginAccountSettingsFragment::class.java.name
                extras.putInt(PluginAccountSettingsFragment.ARG_SERVICE_ID, service.serviceId)
            }
            preferenceScreen.addPreference(preference)
        }
    }
}
