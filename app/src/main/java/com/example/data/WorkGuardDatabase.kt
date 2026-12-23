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
            // Social & Messaging
            ManagedAppRule("com.whatsapp", "WhatsApp", AppCategory.SOCIAL, isLocked = false, isWorkApp = true),
            ManagedAppRule("com.whatsapp.w4b", "WhatsApp Business", AppCategory.SOCIAL, isLocked = false, isWorkApp = true),
            ManagedAppRule("com.instagram.android", "Instagram", AppCategory.SOCIAL, isLocked = true),
            ManagedAppRule("com.facebook.katana", "Facebook", AppCategory.SOCIAL, isLocked = true),
            ManagedAppRule("com.snapchat.android", "Snapchat", AppCategory.SOCIAL, isLocked = true),
            ManagedAppRule("com.twitter.android", "X (Twitter)", AppCategory.SOCIAL, isLocked = true),
            ManagedAppRule("org.telegram.messenger", "Telegram", AppCategory.SOCIAL, isLocked = true),
            // Video & Short Video
            ManagedAppRule("com.google.android.youtube", "YouTube", AppCategory.VIDEO, isLocked = true),
            ManagedAppRule("com.zhiliaoapp.musically", "TikTok", AppCategory.VIDEO, isLocked = true),
            // TV & OTT Streaming
            ManagedAppRule("com.netflix.mediaclient", "Netflix", AppCategory.TV, isLocked = true),
            ManagedAppRule("com.amazon.avod.thirdpartyclient", "Prime Video", AppCategory.TV, isLocked = false),
            ManagedAppRule("in.startv.hotstar", "JioHotstar", AppCategory.TV, isLocked = false),
            ManagedAppRule("com.sonyliv", "SonyLIV", AppCategory.TV, isLocked = false),
            ManagedAppRule("com.graymatrix.did", "ZEE5", AppCategory.TV, isLocked = false),
            ManagedAppRule("com.jio.media.ondemand", "JioCinema", AppCategory.TV, isLocked = false),
            ManagedAppRule("com.mxtech.videoplayer.ad", "MX Player", AppCategory.TV, isLocked = false),
            ManagedAppRule("tv.accedo.airtel.wynk", "Airtel Xstream", AppCategory.TV, isLocked = false),
            // Music Apps
            ManagedAppRule("com.spotify.music", "Spotify", AppCategory.MUSIC, isLocked = true),
            ManagedAppRule("com.google.android.apps.youtube.music", "YouTube Music", AppCategory.MUSIC, isLocked = false),
            ManagedAppRule("com.jio.media.jiobeats", "JioSaavn", AppCategory.MUSIC, isLocked = false),
            ManagedAppRule("com.gaana", "Gaana", AppCategory.MUSIC, isLocked = false),
            ManagedAppRule("com.bsbportal.music", "Wynk Music", AppCategory.MUSIC, isLocked = false),
            ManagedAppRule("com.amazon.mp3", "Amazon Music", AppCategory.MUSIC, isLocked = false),
            ManagedAppRule("com.apple.android.music", "Apple Music", AppCategory.MUSIC, isLocked = false),
            ManagedAppRule("com.sec.android.app.music", "Samsung Music", AppCategory.MUSIC, isLocked = false),
            // Payment & UPI Apps
            ManagedAppRule("com.google.android.apps.nbu.paisa.user", "Google Pay", AppCategory.PAYMENT, isLocked = false),
            ManagedAppRule("com.phonepe.app", "PhonePe", AppCategory.PAYMENT, isLocked = false),
            ManagedAppRule("net.one97.paytm", "Paytm", AppCategory.PAYMENT, isLocked = false),
            ManagedAppRule("in.org.npci.upiapp", "BHIM UPI", AppCategory.PAYMENT, isLocked = false),
            ManagedAppRule("com.dreamplug.androidapp", "CRED", AppCategory.PAYMENT, isLocked = false),
            ManagedAppRule("com.mobikwik_new", "MobiKwik", AppCategory.PAYMENT, isLocked = false),
            ManagedAppRule("com.freecharge.android", "Freecharge", AppCategory.PAYMENT, isLocked = false),
            ManagedAppRule("com.naviapp", "Navi", AppCategory.PAYMENT, isLocked = false),
            ManagedAppRule("money.super.payments", "super.money", AppCategory.PAYMENT, isLocked = false),
            // Alternative App Stores (Google Play Store com.android.vending is always kept allowed)
            ManagedAppRule("com.sec.android.app.samsungapps", "Galaxy Store", AppCategory.STORE, isLocked = false),
            ManagedAppRule("com.xiaomi.mipicks", "GetApps (Xiaomi)", AppCategory.STORE, isLocked = false),
            ManagedAppRule("com.heytap.market", "App Market (Oppo/Realme)", AppCategory.STORE, isLocked = false),
            ManagedAppRule("com.oppo.market", "Oppo Market", AppCategory.STORE, isLocked = false),
            ManagedAppRule("com.bbk.appstore", "V-Appstore (Vivo)", AppCategory.STORE, isLocked = false),
            ManagedAppRule("com.indus.appstore", "Indus Appstore", AppCategory.STORE, isLocked = false),
            ManagedAppRule("com.amazon.venezia", "Amazon Appstore", AppCategory.STORE, isLocked = false),
            ManagedAppRule("com.huawei.appmarket", "AppGallery", AppCategory.STORE, isLocked = false),
            ManagedAppRule("org.fdroid.fdroid", "F-Droid", AppCategory.STORE, isLocked = false),
            ManagedAppRule("com.apkpure.aegon", "APKPure", AppCategory.STORE, isLocked = false),
            ManagedAppRule("com.uptodown", "Uptodown Store", AppCategory.STORE, isLocked = false),
            ManagedAppRule("com.taptap.global", "TapTap", AppCategory.STORE, isLocked = false),
            ManagedAppRule("com.oneplus.mall", "OnePlus Store", AppCategory.STORE, isLocked = false),
            // Shopping, Files, Games & Browser
            ManagedAppRule("com.flipkart.android", "Flipkart", AppCategory.CUSTOM, isLocked = true),
            ManagedAppRule("in.amazon.mShop.android.shopping", "Amazon Shopping/Pay", AppCategory.PAYMENT, isLocked = false),
            ManagedAppRule("com.google.android.apps.nbu.files", "Files by Google", AppCategory.FILES, isLocked = true),
            ManagedAppRule("com.android.documentsui", "System Files", AppCategory.FILES, isLocked = true),
            ManagedAppRule("com.google.android.apps.photos", "Google Photos", AppCategory.FILES, isLocked = true),
            ManagedAppRule("com.google.android.play.games", "Play Games", AppCategory.GAMES, isLocked = true),
            ManagedAppRule("com.android.chrome", "Chrome Browser", AppCategory.BROWSER, isLocked = false),
            // Core Work Apps (unlocked by default)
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
