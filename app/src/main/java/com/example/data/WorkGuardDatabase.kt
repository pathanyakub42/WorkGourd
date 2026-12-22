package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ManagedAppRule::class, FleetDevice::class, AuditLogEntry::class],
    version = 1,
    exportSchema = false,
)
abstract class WorkGuardDatabase : RoomDatabase() {
    abstract fun managedAppDao(): ManagedAppDao
    abstract fun fleetDeviceDao(): FleetDeviceDao
    abstract fun auditLogDao(): AuditLogDao

    companion object {
        @Volatile
        private var INSTANCE: WorkGuardDatabase? = null

        fun getInstance(context: Context): WorkGuardDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WorkGuardDatabase::class.java,
                    "workguard_policy.db",
                ).build().also { INSTANCE = it }
            }
        }

        // Standard Android package catalog presets for business app-lock policies (no fake user data)
        val DEFAULT_APP_CATALOG: List<ManagedAppRule> = listOf(
            // Commonly restricted distraction/file apps requested for business security
            ManagedAppRule("com.google.android.youtube", "YouTube", AppCategory.VIDEO, isLocked = true),
            ManagedAppRule("com.instagram.android", "Instagram", AppCategory.SOCIAL, isLocked = true),
            ManagedAppRule("com.flipkart.android", "Flipkart", AppCategory.CUSTOM, isLocked = true),
            ManagedAppRule("com.google.android.apps.nbu.files", "Files by Google", AppCategory.FILES, isLocked = true),
            ManagedAppRule("com.android.documentsui", "System Files", AppCategory.FILES, isLocked = true),
            ManagedAppRule("com.facebook.katana", "Facebook", AppCategory.SOCIAL, isLocked = true),
            ManagedAppRule("com.zhiliaoapp.musically", "TikTok", AppCategory.VIDEO, isLocked = true),
            ManagedAppRule("com.snapchat.android", "Snapchat", AppCategory.SOCIAL, isLocked = true),
            ManagedAppRule("com.twitter.android", "X (Twitter)", AppCategory.SOCIAL, isLocked = true),
            ManagedAppRule("com.google.android.play.games", "Play Games", AppCategory.GAMES, isLocked = true),
            ManagedAppRule("com.netflix.mediaclient", "Netflix", AppCategory.MEDIA, isLocked = true),
            ManagedAppRule("com.spotify.music", "Spotify", AppCategory.MEDIA, isLocked = true),
            ManagedAppRule("com.android.chrome", "Chrome Browser", AppCategory.BROWSER, isLocked = false),
            ManagedAppRule("com.google.android.apps.photos", "Google Photos", AppCategory.FILES, isLocked = true),
            ManagedAppRule("com.whatsapp", "WhatsApp", AppCategory.WORK, isLocked = false, isWorkApp = true),
            ManagedAppRule("org.telegram.messenger", "Telegram", AppCategory.SOCIAL, isLocked = true),
            // Core work apps allowed in Work Mode
            ManagedAppRule("com.google.android.dialer", "Phone", AppCategory.WORK, isLocked = false, isWorkApp = true),
            ManagedAppRule("com.google.android.gm", "Gmail", AppCategory.WORK, isLocked = false, isWorkApp = true),
            ManagedAppRule("com.google.android.apps.maps", "Google Maps", AppCategory.WORK, isLocked = false, isWorkApp = true),
            ManagedAppRule("com.google.android.calendar", "Calendar", AppCategory.WORK, isLocked = false, isWorkApp = true),
            ManagedAppRule("com.google.android.apps.docs.editors.sheets", "Google Sheets", AppCategory.WORK, isLocked = false, isWorkApp = true),
            ManagedAppRule("com.google.android.apps.docs", "Google Drive", AppCategory.WORK, isLocked = false, isWorkApp = true),
            ManagedAppRule("com.google.android.apps.meetings", "Google Meet", AppCategory.WORK, isLocked = false, isWorkApp = true),
            ManagedAppRule("com.slack", "Slack", AppCategory.WORK, isLocked = false, isWorkApp = true),
            ManagedAppRule("com.microsoft.teams", "Microsoft Teams", AppCategory.WORK, isLocked = false, isWorkApp = true),
            ManagedAppRule("com.google.android.calculator", "Calculator", AppCategory.WORK, isLocked = false, isWorkApp = true),
        )
    }
}
