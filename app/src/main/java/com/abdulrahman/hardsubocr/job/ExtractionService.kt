package com.abdulrahman.hardsubocr.job

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.abdulrahman.hardsubocr.core.Timestamps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps long extractions alive while the screen is off or the app is in the background. */
class ExtractionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var started = false
    private var lastNotify = 0L
    /** 3.0.14: the screen-off test the user started (no job). */
    private var probe: kotlinx.coroutines.Job? = null
    /** 3.0.14: what the screen-off time did to the running job. */
    private var jobWatch: BackgroundWatch? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            JobManager.stop()
            if (!started) stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_PROBE_STOP) {
            probe?.cancel()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_PROBE) {
            if (!started && probe == null) startProbe()
            return START_NOT_STICKY
        }
        goForeground()
        if (!started) {
            started = true
            // a job comes first: the test ends where it is
            probe?.cancel()
            acquireWakeLock()
            val watch = BackgroundWatch(applicationContext, network = false)
            jobWatch = watch
            scope.launch { watch.run() }
            scope.launch {
                JobManager.state.collect { st ->
                    if (st is JobState.Running) {
                        val now = System.currentTimeMillis()
                        if (now - lastNotify > 1000) {
                            lastNotify = now
                            val p = st.progress
                            val pct = (p.fraction * 100).toInt()
                            val text = buildString {
                                if (p.phase.isNotEmpty()) append(p.phase).append('\n')
                                append(
                                    if (p.stage == 1) "${p.subtitlesFound} صورة ترجمة حتى الآن"
                                    else "${p.done}/${p.total}  •  ✓${p.ok}  ○${p.empty}  ✖${p.failed}"
                                )
                                if (!p.etaSec.isNaN()) append("  •  المتبقي ").append(Timestamps.human(p.etaSec))
                            }
                            Notifications.notify(
                                this@ExtractionService, Notifications.ID_PROGRESS,
                                Notifications.progress(this@ExtractionService, p.title.ifEmpty { "استخراج الترجمة" } + " — $pct%", text, pct, p.total == 0 && p.decodeFraction == null)
                            )
                        }
                    }
                }
            }
            JobManager.runIn(scope, applicationContext) { final -> finish(final) }
        }
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val n = Notifications.progress(this, "استخراج الترجمة", "جاري التحضير…", 0, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(Notifications.ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(Notifications.ID_PROGRESS, n)
        }
    }

    private fun acquireWakeLock() {
        // the test and then a job: one set of locks
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HardSubOCR:extract").apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L)
        }
        // 3.0.13: Wi-Fi out of power save with the screen off (Lens, Vision and the AI engines read over
        // the network). Android 14 turned this lock into a low-latency one that works only with the
        // screen on and the app in front — there it does nothing, so it is not taken.
        if (Build.VERSION.SDK_INT < 34) {
            runCatching {
                val wm = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
                @Suppress("DEPRECATION")
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "HardSubOCR:extract").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    /**
     * 3.0.14: what the screen-off time did to the job — in the diagnostic log, and when the phone froze the
     * app or put its CPU to sleep, a note the extraction tab shows with the way to fix it.
     */
    private fun noteScreenOff() {
        val r = jobWatch?.report ?: return
        if (r.offMs < 20_000) return
        val line = BackgroundWatch.describe(r)
        com.abdulrahman.hardsubocr.core.DiagLog.i("Background", "أثناء المهمة: $line")
        val settings = (application as com.abdulrahman.hardsubocr.App).settings
        when (BackgroundWatch.verdict(r, needOff = 20_000)) {
            BackgroundWatch.Verdict.CPU_SLEPT, BackgroundWatch.Verdict.FROZEN -> {
                settings.backgroundStall = r.encode()
                settings.backgroundCardOff = false
            }
            BackgroundWatch.Verdict.OK -> if (r.offMs >= 60_000) settings.backgroundStall = ""
            else -> Unit
        }
    }

    private fun startProbe() {
        val n = Notifications.probe(this, "أطفئ الشاشة دقيقة على الأقل، ثم أضئها.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(Notifications.ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(Notifications.ID_PROGRESS, n)
        }
        // the same locks a job takes: the test measures what a job would get
        acquireWakeLock()
        val began = System.currentTimeMillis()
        val watch = BackgroundWatch(applicationContext, network = true)
        BackgroundProbe.set(BackgroundProbe.State.Running(watch.report, began))
        var shown = 0L
        probe = scope.launch {
            try {
                watch.run { r ->
                    BackgroundProbe.set(BackgroundProbe.State.Running(r, began))
                    val now = System.currentTimeMillis()
                    if (now - shown > 5_000) {
                        shown = now
                        Notifications.notify(
                            this@ExtractionService, Notifications.ID_PROGRESS,
                            Notifications.probe(this@ExtractionService, if (r.offMs == 0L) "أطفئ الشاشة دقيقة على الأقل، ثم أضئها." else "الشاشة مطفأة ${BackgroundWatch.clock(r.offMs)}")
                        )
                    }
                    // a minute with the screen off and back on, or ten minutes in all: the answer is in
                    if ((r.offMs >= 60_000 && r.screenOn) || now - began > 10 * 60_000) probe?.cancel()
                }
            } finally {
                val r = watch.report
                BackgroundProbe.set(BackgroundProbe.State.Done(r))
                val settings = (application as com.abdulrahman.hardsubocr.App).settings
                settings.backgroundProbe = r.encode()
                if (BackgroundWatch.verdict(r) == BackgroundWatch.Verdict.OK) settings.backgroundStall = ""
                com.abdulrahman.hardsubocr.core.DiagLog.i("Background", "اختبار الشاشة المطفأة: ${BackgroundWatch.describe(r)}")
                if (!started) {
                    Notifications.done(this@ExtractionService, "نتيجة اختبار الشاشة المطفأة", BackgroundWatch.describe(r))
                    releaseLocks()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                probe = null
            }
        }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
        runCatching { wifiLock?.let { if (it.isHeld) it.release() } }
    }

    private fun finish(final: JobState) {
        noteScreenOff()
        when (final) {
            is JobState.Done -> Notifications.done(
                this, if (final.stopped) "تم إيقاف الاستخراج" else "✓ اكتمل استخراج الترجمة",
                final.summary + " — " + Timestamps.human(final.elapsedSec)
            )
            is JobState.Error -> Notifications.done(this, "تعذر إكمال الاستخراج", final.message)
            else -> Unit
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Android 15: dataSync services get 6 h per day. Stop cleanly, partial results are kept. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        JobManager.stop()
        stopSelf()
    }

    override fun onDestroy() {
        releaseLocks()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.abdulrahman.hardsubocr.STOP"
        const val ACTION_PROBE = "com.abdulrahman.hardsubocr.PROBE"
        const val ACTION_PROBE_STOP = "com.abdulrahman.hardsubocr.PROBE_STOP"
    }
}
