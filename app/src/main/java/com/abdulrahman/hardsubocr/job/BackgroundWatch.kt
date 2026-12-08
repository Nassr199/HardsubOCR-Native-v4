package com.abdulrahman.hardsubocr.job

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import com.abdulrahman.hardsubocr.core.DiagLog
import com.abdulrahman.hardsubocr.net.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * 3.0.14: whether the app really kept working while the screen was off — measured from inside, not
 * guessed. A tick every second reads two clocks: elapsedRealtime runs on through deep sleep,
 * uptimeMillis stops while the CPU sleeps. A gap between two ticks while the screen is off is time the
 * app did not run:
 * - uptime stopped too → the phone put the CPU to sleep although the job holds a wake lock;
 * - uptime ran on → the phone stayed awake but froze this app.
 * The probe also tries the network every 15 s with the screen off.
 */
class BackgroundWatch(private val context: Context, private val network: Boolean) {

    class Report(
        /** Screen off, measured. */
        val offMs: Long = 0,
        /** Of it, the app did not run. */
        val stalledMs: Long = 0,
        /** Of the stall, the CPU slept. */
        val sleptMs: Long = 0,
        val longestMs: Long = 0,
        val netOk: Int = 0,
        val netFailed: Int = 0,
        val screenOn: Boolean = true
    ) {
        fun encode(): String = listOf(offMs, stalledMs, sleptMs, longestMs, netOk, netFailed).joinToString(",")

        companion object {
            fun decode(s: String?): Report? {
                val v = s?.split(',')?.mapNotNull { it.toLongOrNull() } ?: return null
                if (v.size < 6) return null
                return Report(v[0], v[1], v[2], v[3], v[4].toInt(), v[5].toInt())
            }
        }
    }

    enum class Verdict { TOO_SHORT, OK, CPU_SLEPT, FROZEN, NO_NETWORK }

    @Volatile
    var report = Report()
        private set

    suspend fun run(onTick: (Report) -> Unit = {}) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        var lastElapsed = SystemClock.elapsedRealtime()
        var lastUp = SystemClock.uptimeMillis()
        var lastOn = pm.isInteractive
        var lastNet = 0L
        var r = Report(screenOn = lastOn)
        while (coroutineContext.isActive) {
            delay(TICK_MS)
            val now = SystemClock.elapsedRealtime()
            val up = SystemClock.uptimeMillis()
            val on = pm.isInteractive
            val dt = now - lastElapsed
            val du = up - lastUp
            if (!lastOn) {
                val stall = if (dt > STALL_MS) dt - TICK_MS else 0L
                r = Report(
                    offMs = r.offMs + dt,
                    stalledMs = r.stalledMs + stall,
                    sleptMs = r.sleptMs + if (stall > 0) (dt - du).coerceIn(0, stall) else 0L,
                    longestMs = maxOf(r.longestMs, stall),
                    netOk = r.netOk, netFailed = r.netFailed, screenOn = on
                )
                if (stall > 0) DiagLog.i("Background", "الشاشة مطفأة: لم يعمل التطبيق ${stall / 1000} ث (نام المعالج ${(dt - du).coerceAtLeast(0) / 1000} ث)")
                if (network && now - lastNet >= NET_EVERY_MS) {
                    lastNet = now
                    val ok = reachable()
                    r = Report(r.offMs, r.stalledMs, r.sleptMs, r.longestMs, r.netOk + if (ok) 1 else 0, r.netFailed + if (ok) 0 else 1, on)
                }
            } else {
                r = Report(r.offMs, r.stalledMs, r.sleptMs, r.longestMs, r.netOk, r.netFailed, on)
            }
            if (on != lastOn) DiagLog.i("Background", if (on) "أُضيئت الشاشة" else "أُطفئت الشاشة")
            lastElapsed = now; lastUp = up; lastOn = on
            report = r
            onTick(r)
        }
    }

    /** A small request Google answers with 204 (what Android itself uses to check the connection). */
    private suspend fun reachable(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val req = okhttp3.Request.Builder().url("https://www.gstatic.com/generate_204").get().build()
            Net.client.newBuilder().callTimeout(8, java.util.concurrent.TimeUnit.SECONDS).build()
                .newCall(req).execute().use { it.code == 204 || it.code == 200 }
        }.getOrDefault(false)
    }

    companion object {
        private const val TICK_MS = 1000L
        private const val STALL_MS = 3000L
        private const val NET_EVERY_MS = 15_000L

        fun verdict(r: Report, needOff: Long = 30_000): Verdict = when {
            r.offMs < needOff -> Verdict.TOO_SHORT
            r.stalledMs >= maxOf(5_000L, r.offMs / 10) -> if (r.sleptMs * 2 >= r.stalledMs) Verdict.CPU_SLEPT else Verdict.FROZEN
            r.netFailed > 0 && r.netFailed >= r.netOk -> Verdict.NO_NETWORK
            else -> Verdict.OK
        }

        fun clock(ms: Long): String {
            val s = (ms + 500) / 1000
            return "%d:%02d".format(java.util.Locale.US, s / 60, s % 60)
        }

        /** What happened, in a line. */
        fun describe(r: Report): String = when (verdict(r)) {
            Verdict.TOO_SHORT -> "الشاشة لم تُطفأ مدة كافية (${clock(r.offMs)})"
            Verdict.OK -> "عمل التطبيق والشاشة مطفأة ${clock(r.offMs)}" +
                (if (r.netOk + r.netFailed > 0) "، والشبكة متاحة (${r.netOk}/${r.netOk + r.netFailed})" else "")
            Verdict.CPU_SLEPT -> "نام المعالج ${clock(r.sleptMs)} من ${clock(r.offMs)} والشاشة مطفأة رغم طلب التطبيق إبقاءه يقظًا"
            Verdict.FROZEN -> "جمّد النظام التطبيق ${clock(r.stalledMs)} من ${clock(r.offMs)} والشاشة مطفأة"
            Verdict.NO_NETWORK -> "عمل التطبيق، لكن الشبكة انقطعت عنه والشاشة مطفأة (${r.netFailed} من ${r.netOk + r.netFailed} محاولات)"
        }
    }
}

/** The screen-off test the user starts from the app (3.0.14): its live state for the UI. */
object BackgroundProbe {
    sealed class State {
        data object Idle : State()
        data class Running(val report: BackgroundWatch.Report, val startedAt: Long) : State()
        data class Done(val report: BackgroundWatch.Report) : State()
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    internal fun set(s: State) {
        _state.value = s
    }

    fun start(context: Context): Boolean {
        if (JobManager.isRunning || _state.value is State.Running) return false
        _state.value = State.Running(BackgroundWatch.Report(), System.currentTimeMillis())
        return try {
            androidx.core.content.ContextCompat.startForegroundService(
                context, android.content.Intent(context, ExtractionService::class.java).setAction(ExtractionService.ACTION_PROBE)
            )
            true
        } catch (e: Exception) {
            _state.value = State.Idle
            false
        }
    }

    fun stop(context: Context) {
        if (_state.value !is State.Running) return
        runCatching {
            context.startService(android.content.Intent(context, ExtractionService::class.java).setAction(ExtractionService.ACTION_PROBE_STOP))
        }
    }
}
