package org.freenet.androidnode

import android.content.Context

internal const val APP_REPO_URL = "https://github.com/HostFat/freenet-android-node"
internal const val CORE_REPO_URL = "https://github.com/freenet/freenet-core"

internal fun panelVersionLabels(appVersion: String?, coreVersion: String?): Pair<String, String> {
    val app = appVersion?.trim()?.takeIf { it.isNotEmpty() } ?: "—"
    val core = coreVersion?.trim()?.takeIf { it.isNotEmpty() } ?: "—"
    return "App $app" to "Node $core"
}

internal fun panelVersionLine(appVersion: String?, coreVersion: String?): String {
    val (app, core) = panelVersionLabels(appVersion, coreVersion)
    return "$app · $core"
}

internal fun coreVersionFromBuildInfo(info: String?): String? =
    SemVer.parseFromCoreBuildInfo(info)?.toString()

internal fun changelogLineIfUpdated(current: String?, seen: String?): String? {
    if (current.isNullOrBlank()) return null
    if (seen.isNullOrBlank()) return null
    if (seen == current) return null
    return when {
        current.startsWith("0.13-native") -> "Native Freenet peers over Wi-Fi Direct, with independent mesh and internet connections."
        current.startsWith("0.14-native") -> "Improved first-launch permissions, including offline setup."
        current.startsWith("0.15-native") -> "Private router lab: normal Wi-Fi upstream and Wi-Fi Direct downstream."
        current.startsWith("0.16-native") -> "Experimental app-owned local-only Wi-Fi association in router mode."
        current.startsWith("0.17-native") -> "Local-only Wi-Fi association starts before direct discovery to reduce radio contention."
        current.startsWith("0.18-native") -> "Recognize validated app-owned local-only Wi-Fi without treating it as internet; preserve pinned peer verification."
        current.startsWith("0.19-native") -> "Private router diagnostic: compare default and app-owned UDP source selection without transmitting data."
        current.startsWith("0.20-native") -> "Experimental network-scoped native UDP for private router links, separate from the direct and internet socket."
        current.contains("-native-") || current.endsWith("-mesh") -> "FreeMesh experimental build $current. See the mesh fork's README for build-specific changes and test status."
        else -> AppChangelog.LINE
    }
}

internal object AppChangelog {
    const val PREFS = "app_changelog"
    const val LAST_SEEN_VERSION = "last_seen_version"

    const val LINE =
        "Reduced background CPU and battery usage without slowing page loads: paused dashboard WebView in background, slowed background polling, and tuned mobile core defaults."

    fun pendingLine(context: Context): String? {
        val current = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seen = prefs.getString(LAST_SEEN_VERSION, null)
        val line = changelogLineIfUpdated(current, seen)
        if (seen.isNullOrBlank()) {
            markSeen(context)
        }
        return line
    }

    fun markSeen(context: Context) {
        val current = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(LAST_SEEN_VERSION, current)
            .apply()
    }
}
