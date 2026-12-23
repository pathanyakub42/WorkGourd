package com.example.policy

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.example.data.WorkGuardDatabase

data class InstalledAppEntry(
    val packageName: String,
    val label: String,
)

/**
 * Collects launchable apps (plus known catalog apps installed on the device)
 * for display inside the Owner Console's separate Installed Apps menu.
 * WorkGuard itself and Google Play Store are always excluded so Play Store stays usable.
 */
object InstalledAppsScanner {

    const val PLAY_STORE_PACKAGE = "com.android.vending"
    const val MAX_REPORTED_APPS = 200
    private const val MAX_ENTRY_LEN = 140
    private const val MAX_LABEL_LEN = 45

    fun scanInstalledApps(context: Context): List<InstalledAppEntry> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val map = linkedMapOf<String, String>()

        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(mainIntent, 0)
            }
        } catch (_: Exception) {
            emptyList()
        }

        for (ri in activities) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == selfPkg || pkg == PLAY_STORE_PACKAGE) continue
            if (map.containsKey(pkg)) continue
            val rawLabel = try {
                ri.loadLabel(pm).toString()
            } catch (_: Exception) {
                pkg
            }
            map[pkg] = sanitizeLabel(rawLabel, pkg)
        }

        // Include preset catalog apps that may be installed without a launcher icon (e.g. stores/file tools)
        for (rule in WorkGuardDatabase.DEFAULT_APP_CATALOG) {
            val pkg = rule.packageName
            if (pkg == selfPkg || pkg == PLAY_STORE_PACKAGE || map.containsKey(pkg)) continue
            val exists = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(pkg, 0)
                }
                true
            } catch (_: Exception) {
                false
            }
            if (exists) {
                map[pkg] = sanitizeLabel(rule.appName, pkg)
            }
        }

        return map.entries
            .map { (pkg, label) -> InstalledAppEntry(packageName = pkg, label = label) }
            .sortedBy { it.label.lowercase() }
            .take(MAX_REPORTED_APPS)
    }

    fun encodeForCloud(entries: List<InstalledAppEntry>): List<String> =
        entries
            .take(MAX_REPORTED_APPS)
            .mapNotNull { entry ->
                val pkg = entry.packageName.trim()
                if (pkg.isEmpty() || pkg == PLAY_STORE_PACKAGE) return@mapNotNull null
                val label = sanitizeLabel(entry.label, pkg)
                "$pkg|$label".take(MAX_ENTRY_LEN)
            }

    fun decodeFromCloud(rawList: List<String>): List<InstalledAppEntry> =
        rawList
            .mapNotNull { raw ->
                val parts = raw.split('|', limit = 2)
                val pkg = parts.getOrNull(0)?.trim().orEmpty()
                if (pkg.isEmpty() || pkg == PLAY_STORE_PACKAGE) return@mapNotNull null
                val label = parts.getOrNull(1)?.trim().orEmpty().ifBlank { pkg }
                InstalledAppEntry(packageName = pkg, label = label)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }

    private fun sanitizeLabel(raw: String, fallback: String): String =
        raw.replace("|", " ")
            .replace("\n", " ")
            .trim()
            .ifBlank { fallback }
            .take(MAX_LABEL_LEN)
}
