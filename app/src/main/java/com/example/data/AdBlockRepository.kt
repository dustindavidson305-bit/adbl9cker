package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.example.model.DnsQueryLog
import com.example.model.FilterCategory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

data class AdBlockState(
    val isVpnActive: Boolean = false,
    val blockedCount: Int = 0,
    val totalQueriesCount: Int = 0,
    val estimatedBytesSaved: Long = 0L,
    val categories: List<FilterCategory> = emptyList(),
    val customBlockedDomains: Set<String> = emptySet(),
    val whitelistedDomains: Set<String> = emptySet(),
    val recentLogs: List<DnsQueryLog> = emptyList(),
    val blocklistSize: Int = 0,
    /** Apps the user excluded: their traffic bypasses the VPN tunnel entirely. */
    val excludedApps: Set<String> = emptySet(),
    /** When false, the VPN stays up but every query is passed through unfiltered. */
    val blockingEnabled: Boolean = true,
    /** Id of the DnsProvider currently used as the upstream resolver. */
    val activeProviderId: String = "shield",
    /** Exactly three favourite provider ids, switchable from the notification / QS tiles. */
    val favouriteProviderIds: List<String> = listOf("cloudflare", "adguard", "mullvad")
)

/**
 * An upstream DNS resolver profile. Switching profiles changes which
 * resolver answers allowed queries — it does NOT route traffic through
 * another country (this app has no remote servers at all).
 */
data class DnsProvider(
    val id: String,
    val name: String,
    val shortName: String,
    val primary: String,
    val secondary: String,
    val blurb: String
)

object AdBlockRepository {

    val PROVIDERS: List<DnsProvider> = listOf(
        DnsProvider(
            "shield", "Shield Default", "Shield",
            "8.8.8.8", "1.1.1.1",
            "Google first, Cloudflare backup — the original setup"
        ),
        DnsProvider(
            "cloudflare", "Cloudflare", "Cloudflare",
            "1.1.1.1", "1.0.0.1",
            "Fast, privacy-focused, no filtering of its own"
        ),
        DnsProvider(
            "google", "Google", "Google",
            "8.8.8.8", "8.8.4.4",
            "Google Public DNS, no filtering of its own"
        ),
        DnsProvider(
            "adguard", "AdGuard", "AdGuard",
            "94.140.14.14", "94.140.15.15",
            "AdGuard's servers block ads/trackers upstream too — double layer"
        ),
        DnsProvider(
            "mullvad", "Mullvad", "Mullvad",
            "194.242.2.4", "194.242.2.5",
            "Mullvad's public DNS, no logging, no filtering of its own"
        ),
        DnsProvider(
            "quad9", "Quad9", "Quad9",
            "9.9.9.9", "149.112.112.112",
            "Blocks known malware/phishing domains upstream"
        ),
        DnsProvider(
            "cleanbrowsing", "CleanBrowsing", "CleanBrowsing",
            "185.228.168.9", "185.228.169.9",
            "Family filter — blocks adult content upstream as well"
        )
    )

    fun providerById(id: String): DnsProvider =
        PROVIDERS.firstOrNull { it.id == id } ?: PROVIDERS[0]

    fun activeProvider(): DnsProvider = providerById(_state.value.activeProviderId)

    /** Upstream servers the VPN forwards allowed queries to, in order. */
    fun getUpstreamServers(): List<String> {
        val p = activeProvider()
        return listOf(p.primary, p.secondary)
    }

    fun isBlockingEnabled(): Boolean = _state.value.blockingEnabled

    fun setBlockingEnabled(enabled: Boolean) {
        _state.update { it.copy(blockingEnabled = enabled) }
        persistQuick()
    }

    fun setActiveProvider(providerId: String) {
        if (PROVIDERS.none { it.id == providerId }) return
        _state.update { it.copy(activeProviderId = providerId) }
        persistQuick()
    }

    fun setFavouriteProvider(slot: Int, providerId: String) {
        if (slot !in 0..2 || PROVIDERS.none { it.id == providerId }) return
        _state.update { current ->
            val favs = current.favouriteProviderIds.toMutableList()
            while (favs.size < 3) favs.add(PROVIDERS[0].id)
            favs[slot] = providerId
            current.copy(favouriteProviderIds = favs)
        }
        persistQuick()
    }

    private fun persistQuick() {
        val sp = prefs ?: return
        val current = _state.value
        sp.edit()
            .putBoolean(KEY_BLOCKING_ENABLED, current.blockingEnabled)
            .putString(KEY_ACTIVE_PROVIDER, current.activeProviderId)
            .putString(KEY_FAVOURITES, current.favouriteProviderIds.joinToString(","))
            .apply()
    }

    private val defaultCategories = listOf(
        FilterCategory(
            id = "gaming",
            name = "Mobile Game Ad Networks",
            description = "Blocks interstitial, rewarded, and banner ads inside mobile games",
            domains = listOf(
                "unityads.unity3d.com",
                "applovin.com",
                "applvn.com",
                "admob.com",
                "googleads.g.doubleclick.net",
                "vungle.com",
                "ironsource.com",
                "supersonicads.com",
                "chartboost.com",
                "mintegral.com",
                "pangle.io",
                "tapjoy.com",
                "adcolony.com",
                "inmobi.com",
                "fyber.com",
                "startapp.com",
                "smaato.com"
            ),
            isEnabled = true
        ),
        FilterCategory(
            id = "trackers",
            name = "Tracking & User Profiling",
            description = "Blocks behavioral trackers, telemetry, and conversion pixels",
            domains = listOf(
                "graph.facebook.com",
                "adjust.com",
                "appsflyer.com",
                "branch.io",
                "crashlytics.com",
                "flurry.com",
                "bytedance.com",
                "snssdk.com",
                "scorecardresearch.com",
                "quantserve.com",
                "moatads.com"
            ),
            isEnabled = true
        ),
        FilterCategory(
            id = "web_ads",
            name = "Web & Interstitial Ad Networks",
            description = "Stops popup, banner, video, and programmatic ad exchange networks",
            domains = listOf(
                "doubleclick.net",
                "adservice.google.com",
                "pagead2.googlesyndication.com",
                "googlesyndication.com",
                "ads.mopub.com",
                "outbrain.com",
                "taboola.com",
                "criteo.com",
                "pubmatic.com",
                "openx.net",
                "rubiconproject.com",
                "casalemedia.com",
                "advertising.com",
                "adtechus.com",
                "yieldmo.com",
                "sovrn.com",
                "indexexchange.com",
                "media.net",
                "amazon-adsystem.com",
                "adsystem.com",
                "adnxs.com",
                "adsrvr.org",
                "bidswitch.net",
                "smartadserver.com",
                "adform.net",
                "spotxchange.com",
                "teads.tv",
                "triplelift.com",
                "sharethrough.com",
                "conversantmedia.com",
                "contextweb.com",
                "districtm.io",
                "gumgum.com",
                "loopme.com"
            ),
            isEnabled = true
        )
    )

    private val _state = MutableStateFlow(
        AdBlockState(
            categories = defaultCategories
        )
    )
    val state: StateFlow<AdBlockState> = _state.asStateFlow()

    // ------------------------------------------------------------------
    // Persistence + bundled core blocklist
    // ------------------------------------------------------------------

    private const val TAG = "AdBlockRepository"
    private const val PREFS_NAME = "adblock_prefs"
    private const val KEY_CUSTOM_BLOCKED = "custom_blocked"
    private const val KEY_WHITELISTED = "whitelisted"
    private const val KEY_DISABLED_CATEGORIES = "disabled_categories"
    private const val KEY_EXCLUDED_APPS = "excluded_apps"
    private const val KEY_BLOCKING_ENABLED = "blocking_enabled"
    private const val KEY_ACTIVE_PROVIDER = "active_provider"
    private const val KEY_FAVOURITES = "favourite_providers"
    private const val BLOCKLIST_ASSET = "blocklist.txt"

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var coreBlocklist: Set<String> = emptySet()

    @Volatile
    private var initialized = false

    /**
     * Load persisted rules and the bundled core blocklist. Safe to call
     * from both the activity and the VPN service; only the first call
     * does work. The blocklist (77k+ domains from the StevenBlack hosts
     * project, MIT-licensed) loads on a background thread so startup
     * never blocks.
     */
    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val appContext = context.applicationContext
        val sp = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp

        val savedBlocked = sp.getStringSet(KEY_CUSTOM_BLOCKED, emptySet()) ?: emptySet()
        val savedWhitelist = sp.getStringSet(KEY_WHITELISTED, emptySet()) ?: emptySet()
        val disabledCats = sp.getStringSet(KEY_DISABLED_CATEGORIES, emptySet()) ?: emptySet()
        val savedExcluded = sp.getStringSet(KEY_EXCLUDED_APPS, emptySet()) ?: emptySet()
        val savedBlocking = sp.getBoolean(KEY_BLOCKING_ENABLED, true)
        val savedProvider = sp.getString(KEY_ACTIVE_PROVIDER, "shield") ?: "shield"
        val savedFavs = (sp.getString(KEY_FAVOURITES, null) ?: "")
            .split(",")
            .map { it.trim() }
            .filter { id -> PROVIDERS.any { it.id == id } }

        _state.update { current ->
            current.copy(
                customBlockedDomains = savedBlocked.toSet(),
                whitelistedDomains = savedWhitelist.toSet(),
                excludedApps = savedExcluded.toSet(),
                blockingEnabled = savedBlocking,
                activeProviderId = if (PROVIDERS.any { it.id == savedProvider }) savedProvider else "shield",
                favouriteProviderIds = if (savedFavs.size == 3) savedFavs else current.favouriteProviderIds,
                categories = current.categories.map { cat ->
                    if (cat.id in disabledCats) cat.copy(isEnabled = false) else cat
                }
            )
        }

        Thread({
            try {
                val domains = HashSet<String>(90_000)
                appContext.assets.open(BLOCKLIST_ASSET).bufferedReader().useLines { lines ->
                    for (line in lines) {
                        val d = line.trim()
                        if (d.isNotEmpty()) domains.add(d)
                    }
                }
                coreBlocklist = domains
                _state.update { it.copy(blocklistSize = domains.size) }
                Log.i(TAG, "Core blocklist loaded: ${domains.size} domains")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load core blocklist", e)
            }
        }, "BlocklistLoader").start()
    }

    fun toggleExcludedApp(packageName: String, excluded: Boolean) {
        _state.update { current ->
            val updated = if (excluded) current.excludedApps + packageName else current.excludedApps - packageName
            current.copy(excludedApps = updated)
        }
        persist()
    }

    fun getExcludedApps(): Set<String> = _state.value.excludedApps

    private fun persist() {
        val sp = prefs ?: return
        val current = _state.value
        sp.edit()
            .putStringSet(KEY_CUSTOM_BLOCKED, current.customBlockedDomains)
            .putStringSet(KEY_WHITELISTED, current.whitelistedDomains)
            .putStringSet(
                KEY_DISABLED_CATEGORIES,
                current.categories.filter { !it.isEnabled }.map { it.id }.toSet()
            )
            .putStringSet(KEY_EXCLUDED_APPS, current.excludedApps)
            .apply()
    }

    fun setVpnActive(active: Boolean) {
        _state.update { it.copy(isVpnActive = active) }
    }

    private fun matchesDomain(domain: String, rule: String): Boolean =
        domain == rule || domain.endsWith(".$rule")

    fun isDomainBlocked(rawDomain: String): Pair<Boolean, String?> {
        val domain = rawDomain.lowercase(Locale.ROOT).trim().trimEnd('.')
        if (domain.isEmpty()) return Pair(false, null)

        val currentState = _state.value

        // Check whitelist first
        for (whitelisted in currentState.whitelistedDomains) {
            if (matchesDomain(domain, whitelisted)) {
                return Pair(false, null)
            }
        }

        // Check custom blocked domains
        for (blocked in currentState.customBlockedDomains) {
            if (matchesDomain(domain, blocked)) {
                return Pair(true, "Custom Rule")
            }
        }

        // Check active categories
        for (category in currentState.categories) {
            if (category.isEnabled) {
                for (adDomain in category.domains) {
                    if (matchesDomain(domain, adDomain)) {
                        return Pair(true, category.name)
                    }
                }
            }
        }

        // Check the bundled core blocklist: the domain itself or any
        // parent domain of it may be listed.
        val blocklist = coreBlocklist
        if (blocklist.isNotEmpty()) {
            var candidate = domain
            while (true) {
                if (blocklist.contains(candidate)) {
                    return Pair(true, "Core Blocklist")
                }
                val dot = candidate.indexOf('.')
                if (dot < 0) break
                candidate = candidate.substring(dot + 1)
                // Stop before bare TLDs.
                if (!candidate.contains('.')) {
                    if (blocklist.contains(candidate)) return Pair(true, "Core Blocklist")
                    break
                }
            }
        }

        return Pair(false, null)
    }

    /**
     * Known ad-network event / verification hosts. These are the endpoints
     * apps ping when an ad is loaded, started, finished or verified — the
     * calls that carry "watched / skipped / completed" reporting back to
     * the network. At the DNS layer we can see THAT the call happened,
     * when, and whether it was blocked; the payload itself travels inside
     * HTTPS and is not visible (or forgeable) from here.
     */
    private val beaconHosts = listOf(
        "unityads.unity3d.com" to "UnityAds",
        "applovin.com" to "AppLovin",
        "vungle.com" to "Vungle / Liftoff",
        "ironsource.com" to "ironSource",
        "supersonicads.com" to "ironSource",
        "chartboost.com" to "Chartboost",
        "admob.com" to "AdMob",
        "googleads.g.doubleclick.net" to "AdMob / Google Ads",
        "pagead2.googlesyndication.com" to "Google Ads",
        "adcolony.com" to "AdColony",
        "mintegral.com" to "Mintegral",
        "pangle.io" to "Pangle / TikTok",
        "tapjoy.com" to "Tapjoy",
        "inmobi.com" to "InMobi",
        "fyber.com" to "Fyber / DT",
        "smaato.com" to "Smaato",
        "startapp.com" to "StartApp",
        "graph.facebook.com" to "Meta Audience Network"
    )

    /** Returns the ad network name if [rawDomain] is a known ad beacon host. */
    fun classifyBeacon(rawDomain: String): String? {
        val domain = rawDomain.lowercase(Locale.ROOT).trim().trimEnd('.')
        for ((host, label) in beaconHosts) {
            if (matchesDomain(domain, host)) return label
        }
        return null
    }

    fun recordQuery(domain: String, isBlocked: Boolean, category: String?) {
        val beaconLabel = classifyBeacon(domain)
        val newLog = DnsQueryLog(
            domain = domain,
            isBlocked = isBlocked,
            category = category,
            timestamp = System.currentTimeMillis(),
            isBeacon = beaconLabel != null,
            beaconLabel = beaconLabel
        )

        _state.update { current ->
            val updatedLogs = (listOf(newLog) + current.recentLogs).take(100)
            val newBlocked = if (isBlocked) current.blockedCount + 1 else current.blockedCount
            val newTotal = current.totalQueriesCount + 1
            // Average ad script/asset request saved estimate ~ 42 KB
            val newBytesSaved = if (isBlocked) current.estimatedBytesSaved + (42 * 1024L) else current.estimatedBytesSaved

            current.copy(
                blockedCount = newBlocked,
                totalQueriesCount = newTotal,
                estimatedBytesSaved = newBytesSaved,
                recentLogs = updatedLogs
            )
        }
    }

    fun toggleCategory(categoryId: String, enabled: Boolean) {
        _state.update { current ->
            val updated = current.categories.map { cat ->
                if (cat.id == categoryId) cat.copy(isEnabled = enabled) else cat
            }
            current.copy(categories = updated)
        }
        persist()
    }

    fun addCustomBlocked(rawDomain: String): Boolean {
        val domain = rawDomain.trim().lowercase(Locale.ROOT).trimEnd('.')
            .removePrefix("https://").removePrefix("http://").substringBefore('/')
        if (domain.isBlank()) return false
        _state.update { current ->
            current.copy(
                customBlockedDomains = current.customBlockedDomains + domain,
                whitelistedDomains = current.whitelistedDomains - domain
            )
        }
        persist()
        return true
    }

    fun removeCustomBlocked(domain: String) {
        _state.update { current ->
            current.copy(customBlockedDomains = current.customBlockedDomains - domain)
        }
        persist()
    }

    fun addWhitelist(rawDomain: String): Boolean {
        val domain = rawDomain.trim().lowercase(Locale.ROOT).trimEnd('.')
            .removePrefix("https://").removePrefix("http://").substringBefore('/')
        if (domain.isBlank()) return false
        _state.update { current ->
            current.copy(
                whitelistedDomains = current.whitelistedDomains + domain,
                customBlockedDomains = current.customBlockedDomains - domain
            )
        }
        persist()
        return true
    }

    fun removeWhitelist(domain: String) {
        _state.update { current ->
            current.copy(whitelistedDomains = current.whitelistedDomains - domain)
        }
        persist()
    }

    fun clearStats() {
        _state.update { current ->
            current.copy(
                blockedCount = 0,
                totalQueriesCount = 0,
                estimatedBytesSaved = 0L,
                recentLogs = emptyList()
            )
        }
    }

    fun simulateTestQuery(domain: String) {
        val (isBlocked, category) = isDomainBlocked(domain)
        recordQuery(domain, isBlocked, category)
    }
}
