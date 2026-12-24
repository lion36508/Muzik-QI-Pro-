package org.schabi.newpipe.about

import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.google.android.material.tabs.TabLayoutMediator
import org.schabi.newpipe.BuildConfig
import org.schabi.newpipe.R
import org.schabi.newpipe.databinding.ActivityAboutBinding
import org.schabi.newpipe.databinding.FragmentAboutBinding
import org.schabi.newpipe.util.Localization
import org.schabi.newpipe.util.ThemeHelper

class AboutActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_OPEN_PRIVACY = "com.muzikqi.pro.about.OPEN_PRIVACY"
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Compatibility bridge only. Muzik owns About, privacy and licence presentation.
        val section = if (intent.getBooleanExtra(EXTRA_OPEN_PRIVACY, false)) "privacy" else "about"
        startActivity(
            android.content.Intent(this, org.schabi.newpipe.MuzikMainActivity::class.java)
                .putExtra(org.schabi.newpipe.MuzikMainActivity.EXTRA_SETTINGS_SECTION, section)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
        return

        Localization.assureCorrectAppLanguage(this)
        ThemeHelper.setTheme(this)
        title = getString(R.string.title_activity_about_new)

        val aboutBinding = ActivityAboutBinding.inflate(layoutInflater)
        setContentView(aboutBinding.root)
        setSupportActionBar(aboutBinding.aboutToolbar)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val mAboutStateAdapter = AboutStateAdapter(this)
        aboutBinding.aboutViewPager2.adapter = mAboutStateAdapter
        TabLayoutMediator(
            aboutBinding.aboutTabLayout,
            aboutBinding.aboutViewPager2
        ) { tab, position ->
            tab.setText(mAboutStateAdapter.getPageTitle(position))
        }.attach()
        if (intent.getBooleanExtra(EXTRA_OPEN_PRIVACY, false)) {
            aboutBinding.aboutViewPager2.setCurrentItem(2, false)
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    class AboutFragment : Fragment() {
        override fun onCreateView(
            inflater: LayoutInflater,
            container: ViewGroup?,
            savedInstanceState: Bundle?
        ): View {
            FragmentAboutBinding.inflate(inflater, container, false).apply {
                aboutAppVersion.text = BuildConfig.VERSION_NAME
                return root
            }
        }
    }

    class LicensesFragment : Fragment() {
        override fun onCreateView(
            inflater: LayoutInflater,
            container: ViewGroup?,
            savedInstanceState: Bundle?
        ): View {
            val licenseText = try {
                requireContext().assets.open("licenses/GPL-3.0.txt")
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
            } catch (e: Exception) {
                getString(R.string.licenses_unavailable)
            }

            val body = TextView(requireContext()).apply {
                text = getString(R.string.licenses_intro) + "\n\n" + licenseText
                textSize = 13f
                typeface = Typeface.MONOSPACE
                setTextIsSelectable(true)
                val inset = (18 * resources.displayMetrics.density).toInt()
                setPadding(inset, inset, inset, inset)
            }
            return ScrollView(requireContext()).apply {
                isFillViewport = true
                addView(body)
            }
        }
    }

    class PrivacyFragment : Fragment() {
        override fun onCreateView(
            inflater: LayoutInflater,
            container: ViewGroup?,
            savedInstanceState: Bundle?
        ): View {
            val body = TextView(requireContext()).apply {
                text = listOf(
                    getString(R.string.privacy_intro_new),
                    getString(R.string.privacy_services_new),
                    getString(R.string.privacy_dns_new),
                    getString(R.string.privacy_storage_new),
                    getString(R.string.privacy_reports_new),
                    getString(R.string.privacy_disclaimer_new)
                ).joinToString("\n\n")
                textSize = 15f
                setTextIsSelectable(true)
                val inset = (20 * resources.displayMetrics.density).toInt()
                setPadding(inset, inset, inset, inset)
            }
            return ScrollView(requireContext()).apply {
                isFillViewport = true
                addView(body)
            }
        }
    }


    private class AboutStateAdapter(fa: FragmentActivity) : FragmentStateAdapter(fa) {
        private val posAbout = 0
        private val posLicenses = 1
        private val posPrivacy = 2
        private val totalCount = 3

        override fun createFragment(position: Int): Fragment {
            return when (position) {
                posAbout -> AboutFragment()
                posLicenses -> LicensesFragment()
                posPrivacy -> PrivacyFragment()
                else -> throw IllegalArgumentException("Unknown position for ViewPager2")
            }
        }

        override fun getItemCount(): Int {
            return totalCount
        }

        fun getPageTitle(position: Int): Int {
            return when (position) {
                posAbout -> R.string.tab_about
                posLicenses -> R.string.tab_licenses
                posPrivacy -> R.string.tab_privacy_new
                else -> throw IllegalArgumentException("Unknown position for ViewPager2")
            }
        }
    }
}
