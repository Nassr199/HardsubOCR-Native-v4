package com.abdulrahman.hardsubocr.job

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationManager
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * 3.0.14: what decides whether an extraction keeps running with the screen off, read from the system
 * itself, and the system's own pages that change each of it.
 *
 * The job runs in a foreground service (its notification) holding a partial wake lock: stock Android
 * keeps such a process running and online in Doze. What can still stop it, each readable here:
 * - the notification refused (Android 13+), or its channel turned off;
 * - battery optimisation (not on Doze's allow list): many makers stop or freeze such apps;
 * - "Restricted" battery use (ActivityManager.isBackgroundRestricted) or the restricted standby bucket;
 * - Data Saver restricting the app's background data.
 * The makers' own switches (Xiaomi's autostart and the like) have no API: their pages are opened, and
 * [BackgroundWatch] measures what really happens with the screen off.
 */
object Background {

    /** The phone maker's family, for its own background page. */
    enum class Maker(val label: String) {
        XIAOMI("Xiaomi"), SAMSUNG("Samsung"), HUAWEI("Huawei / Honor"), OPPO("OPPO / realme / OnePlus"), VIVO("vivo"), OTHER("")
    }

    fun maker(manufacturer: String = Build.MANUFACTURER, brand: String = Build.BRAND): Maker {
        val m = (manufacturer + " " + brand).lowercase()
        return when {
            "xiaomi" in m || "redmi" in m || "poco" in m -> Maker.XIAOMI
            "samsung" in m -> Maker.SAMSUNG
            "huawei" in m || "honor" in m -> Maker.HUAWEI
            "oppo" in m || "realme" in m || "oneplus" in m -> Maker.OPPO
            "vivo" in m || "iqoo" in m -> Maker.VIVO
            else -> Maker.OTHER
        }
    }

    /** Where the maker keeps the switch no app can read; null when the battery exemption is all it takes. */
    fun makerSteps(maker: Maker): String? = when (maker) {
        Maker.XIAOMI -> "فعّل «التشغيل التلقائي» للتطبيق، وفي إعدادات التطبيق اجعل «توفير البطارية» على «بلا قيود»."
        Maker.SAMSUNG -> "في إعدادات التطبيق ← البطارية اختر «غير مقيد»، وأخرجه من «التطبيقات النائمة» إن كان فيها."
        Maker.HUAWEI -> "في «تشغيل التطبيقات» أوقف الإدارة التلقائية للتطبيق وفعّل «التشغيل في الخلفية»."
        Maker.OPPO -> "فعّل «التشغيل التلقائي»، وفي إعدادات التطبيق ← استخدام البطارية فعّل «السماح بالنشاط في الخلفية»."
        Maker.VIVO -> "اسمح للتطبيق بـ«استهلاك عالٍ للطاقة في الخلفية» و«التشغيل التلقائي»."
        Maker.OTHER -> null
    }

    /** The makers' own pages for apps that run in the background, newest first. */
    private fun makerPages(maker: Maker): List<ComponentName> = when (maker) {
        Maker.XIAOMI -> listOf(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
        Maker.HUAWEI -> listOf(
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity")
        )
        Maker.OPPO -> listOf(
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
            ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity")
        )
        Maker.VIVO -> listOf(
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager")
        )
        else -> emptyList()
    }

    // ------------------------------------------------------------------ what the system says

    /** Exempt from battery optimisation (Doze's allow list). */
    fun batteryExempt(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
    }

    /** The job's notification can show: the permission (Android 13+), the app's switch, the progress channel. */
    fun notificationsAllowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(Notifications.CH_PROGRESS)
            if (ch != null && ch.importance == NotificationManager.IMPORTANCE_NONE) return false
        }
        return true
    }

    /** The user set the app's battery use to «Restricted», or the system put it in the restricted bucket. */
    fun restricted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (am != null && runCatching { am.isBackgroundRestricted }.getOrDefault(false)) return true
        if (Build.VERSION.SDK_INT >= 30) {
            val us = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            if (us != null && runCatching { us.appStandbyBucket }.getOrDefault(0) >= UsageStatsManager.STANDBY_BUCKET_RESTRICTED) return true
        }
        return false
    }

    /** Data Saver is on and the app is not allowed background data. */
    fun dataSaverRestricts(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        return runCatching { cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED }.getOrDefault(false)
    }

    /** Battery Saver is on (it narrows what every app may do in the background). */
    fun powerSave(context: Context): Boolean =
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true

    // ------------------------------------------------------------------ the system's own pages

    /** The system's question «allow this app to always run in the background?». */
    fun batteryExemptionRequest(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.packageName))

    fun notificationSettings(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    /** The app's page: its battery use («Unrestricted») and the rest. */
    fun appDetails(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))

    /** Data Saver's exception for this app. */
    fun dataSaverSettings(context: Context): Intent =
        Intent(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS, Uri.parse("package:" + context.packageName))

    fun batterySaverSettings(): Intent = Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)

    /** The maker's page that this phone really has, or null (then the app's own page). */
    fun makerPage(context: Context, maker: Maker): Intent? {
        val pm = context.packageManager
        for (c in makerPages(maker)) {
            val i = Intent().setComponent(c)
            val info = runCatching { pm.getActivityInfo(c, 0) }.getOrNull() ?: continue
            if (info.exported) return i
        }
        return null
    }

    /** Has this phone a maker's page to open? */
    fun hasMakerPage(context: Context, maker: Maker): Boolean = makerPage(context, maker) != null
}
