package com.abdulrahman.hardsubocr.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.abdulrahman.hardsubocr.job.Background
import com.abdulrahman.hardsubocr.job.BackgroundProbe
import com.abdulrahman.hardsubocr.job.BackgroundWatch
import com.abdulrahman.hardsubocr.job.JobManager
import com.abdulrahman.hardsubocr.job.JobState
import com.abdulrahman.hardsubocr.ui.theme.Amber
import com.abdulrahman.hardsubocr.ui.theme.Bad
import com.abdulrahman.hardsubocr.ui.theme.Good
import com.abdulrahman.hardsubocr.ui.theme.swashTitle

/** What the system says about this app's background work, read again whenever the app comes back. */
data class BackgroundStatus(
    val notifications: Boolean,
    val battery: Boolean,
    val restricted: Boolean,
    val dataSaver: Boolean,
    val powerSave: Boolean
) {
    /** Everything the app can read is set (Battery Saver is the user's choice for the whole phone). */
    val ready: Boolean get() = notifications && battery && !restricted && !dataSaver
}

private fun readStatus(context: Context) = BackgroundStatus(
    notifications = Background.notificationsAllowed(context),
    battery = Background.batteryExempt(context),
    restricted = Background.restricted(context),
    dataSaver = Background.dataSaverRestricts(context),
    powerSave = Background.powerSave(context)
)

@Composable
fun rememberBackgroundStatus(): BackgroundStatus {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    // a system page (permission, battery, data) returns to the app: read again
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose { }
    }
    return remember(tick) { readStatus(context) }
}

private fun ManagedActivityResultLauncher<Intent, ActivityResult>.open(intent: Intent): Boolean = try {
    launch(intent); true
} catch (e: ActivityNotFoundException) {
    false
} catch (e: SecurityException) {
    false
}

/**
 * «ضبط الآن»: the system's own dialogs and pages one after another, each only when the system says it
 * is needed — the notification permission, the battery exemption, «Restricted» battery use, Data Saver,
 * and last the maker's page for its own switch (no API reads it).
 */
class BackgroundSetup(val start: () -> Unit, val busy: Boolean)

@Composable
fun rememberBackgroundSetup(): BackgroundSetup {
    val context = LocalContext.current
    val maker = remember { Background.maker() }
    var step by remember { mutableIntStateOf(-1) }
    val system = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { step += 1 }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // refused for good, the system asks no more: its notification page
        if (granted || !system.open(Background.notificationSettings(context))) step += 1
    }
    LaunchedEffect(step) {
        when (step) {
            0 -> when {
                Background.notificationsAllowed(context) -> step = 1
                Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                !system.open(Background.notificationSettings(context)) -> step = 1
            }
            1 -> if (Background.batteryExempt(context) || !system.open(Background.batteryExemptionRequest(context))) step = 2
            2 -> if (!Background.restricted(context) || !system.open(Background.appDetails(context))) step = 3
            3 -> if (!Background.dataSaverRestricts(context) || !system.open(Background.dataSaverSettings(context))) step = 4
            4 -> {
                val page = Background.makerPage(context, maker)
                if (page == null || !system.open(page)) step = 5
            }
            5 -> step = -1
        }
    }
    return BackgroundSetup(start = { if (step < 0) step = 0 }, busy = step >= 0)
}

/** One thing the system decides: a green check when set, an amber dot and its own button when not. */
@Composable
private fun StatusRow(ok: Boolean, title: String, okText: String, needText: String, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (ok) Icon(Icons.Filled.CheckCircle, null, tint = Good, modifier = Modifier.size(20.dp))
            else Box(Modifier.size(10.dp).background(Amber, CircleShape))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(swashTitle(title), style = MaterialTheme.typography.bodyLarge)
            Hint(if (ok) okText else needText)
        }
        if (!ok) {
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(onClick = onClick) { Text(action, maxLines = 1) }
        }
    }
}

/** The system's switches, each with the page that changes it. [all]: also those already set. */
@Composable
private fun StatusRows(status: BackgroundStatus, all: Boolean) {
    val context = LocalContext.current
    val system = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) system.open(Background.notificationSettings(context))
    }
    if (all || !status.notifications) StatusRow(
        status.notifications, "إشعار الاستخراج", "مسموح",
        "يُظهر التقدّم، ومعه يعدّ النظام الاستخراج عملًا ظاهرًا لا يُوقف", "السماح"
    ) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else system.open(Background.notificationSettings(context))
    }
    if (all || !status.battery) StatusRow(
        status.battery, "تحسين البطارية", "التطبيق مستثنى",
        "النظام يوقف التطبيق في الخلفية لتوفير البطارية", "استثناء"
    ) { if (!system.open(Background.batteryExemptionRequest(context))) system.open(Background.appDetails(context)) }
    if (all || status.restricted) StatusRow(
        !status.restricted, "تقييد الخلفية", "غير مقيّد",
        "استخدام البطارية للتطبيق «مقيّد»: لا يعمل في الخلفية أبدًا", "إزالة"
    ) { system.open(Background.appDetails(context)) }
    if (all || status.dataSaver) StatusRow(
        !status.dataSaver, "توفير البيانات", "لا يمنع التطبيق",
        "يمنع التطبيق من الشبكة في الخلفية، فتتوقف القراءة بـ Lens وغيره", "السماح"
    ) { system.open(Background.dataSaverSettings(context)) }
    if (all) StatusRow(
        !status.powerSave, "توفير الطاقة", "متوقف",
        "مفعّل الآن: يقلّص ما تفعله التطبيقات في الخلفية حتى المستثناة", "الإعدادات"
    ) { system.open(Background.batterySaverSettings()) }
}

/** The page that fixes what a stall or a test found: the right one of the system's pages. */
private fun fixFor(context: Context, verdict: BackgroundWatch.Verdict, status: BackgroundStatus): Intent? = when (verdict) {
    BackgroundWatch.Verdict.CPU_SLEPT -> if (!status.battery) Background.batteryExemptionRequest(context)
    else Background.makerPage(context, Background.maker()) ?: Background.appDetails(context)
    BackgroundWatch.Verdict.FROZEN -> Background.makerPage(context, Background.maker()) ?: Background.appDetails(context)
    BackgroundWatch.Verdict.NO_NETWORK -> if (status.dataSaver) Background.dataSaverSettings(context) else Background.appDetails(context)
    else -> null
}

private fun verdictColor(v: BackgroundWatch.Verdict): Color = when (v) {
    BackgroundWatch.Verdict.OK -> Good
    BackgroundWatch.Verdict.TOO_SHORT -> Amber
    else -> Bad
}

/** A measured result in a soft box of its colour. */
@Composable
private fun ResultBox(text: String, color: Color) {
    Text(
        text,
        Modifier.fillMaxWidth().background(color.copy(alpha = 0.12f), RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface
    )
}

/**
 * The extraction tab's card: on the first run, and again after a job the phone stopped with the screen
 * off — what is not set, «ضبط الآن» through the system's own dialogs, and «لاحقًا».
 */
@Composable
fun BackgroundCard(vm: MainViewModel, status: BackgroundStatus, modifier: Modifier = Modifier) {
    val setup = rememberBackgroundSetup()
    val stall = vm.backgroundStall
    SectionCard(
        "الاستخراج والشاشة مطفأة", "🔋", modifier,
        subtitle = if (stall != null) "توقف آخر استخراج حين أُطفئت الشاشة" else "اضبطه مرة واحدة ليكمل في الخلفية"
    ) {
        if (stall != null) {
            ResultBox("في آخر استخراج: " + BackgroundWatch.describe(stall) + ".", Bad)
            Spacer(Modifier.height(6.dp))
        }
        StatusRows(status, all = false)
        val maker = remember { Background.maker() }
        Background.makerSteps(maker)?.let { Hint("ولأجهزة ${maker.label}: $it", Modifier.padding(top = 4.dp)) }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = setup.start, enabled = !setup.busy, modifier = Modifier.weight(1f)) { Text("ضبط الآن") }
            TextButton(onClick = { vm.hideBackgroundCard() }) { Text("لاحقًا") }
        }
    }
}

/** Settings → «العمل في الخلفية». */
@Composable
fun BackgroundPage(vm: MainViewModel) {
    val context = LocalContext.current
    val status = rememberBackgroundStatus()
    val maker = remember { Background.maker() }
    val setup = rememberBackgroundSetup()
    val system = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    val probe by BackgroundProbe.state.collectAsState()
    val job by JobManager.state.collectAsState()

    SettingsCard(null) {
        Hint(
            "يعمل الاستخراج في خدمة ظاهرة بإشعار، ويُبقي المعالج يقظًا" +
                (if (Build.VERSION.SDK_INT < 34) " وWi‑Fi نشطًا" else "") +
                ". أندرويد يحترم ذلك والشاشة مطفأة، لكن كثيرًا من الشركات توقف التطبيق رغمه ما لم يُستثنَ. " +
                "هنا ما يقرؤه التطبيق من النظام نفسه، وكل زر يفتح صفحة النظام التي تغيّره. إذن الإنترنت يمنحه أندرويد عند التثبيت."
        )
    }
    SettingsCard("ما يقوله النظام") {
        StatusRows(status, all = true)
        Spacer(Modifier.height(6.dp))
        FilledTonalButton(onClick = setup.start, enabled = !setup.busy && !status.ready, modifier = Modifier.fillMaxWidth()) {
            Text(if (status.ready) "كل ما يقرؤه التطبيق مضبوط" else "ضبط الكل الآن")
        }
    }
    Background.makerSteps(maker)?.let { steps ->
        SettingsCard("إعدادات ${maker.label}") {
            Hint("مفتاح خاص بالشركة لا يقرؤه أي تطبيق: $steps")
            Spacer(Modifier.height(8.dp))
            val page = remember { Background.makerPage(context, maker) }
            OutlinedButton(onClick = { system.open(page ?: Background.appDetails(context)) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (page != null) "فتح صفحة ${maker.label}" else "فتح إعدادات التطبيق", maxLines = 1)
            }
        }
    }
    SettingsCard("اختبار حقيقي") {
        Hint("يقيس التطبيق بنفسه ما يحدث له: ابدأ الاختبار، أطفئ الشاشة دقيقة على الأقل، ثم أضئها. يظهر هل عمل التطبيق طوال الوقت، وإن توقف فهل نام المعالج أم جمّده النظام، وهل بقيت الشبكة متاحة.")
        Spacer(Modifier.height(8.dp))
        when (val p = probe) {
            is BackgroundProbe.State.Running -> {
                ResultBox(
                    if (p.report.offMs == 0L) "يعمل الآن: أطفئ الشاشة." else "الشاشة مطفأة ${BackgroundWatch.clock(p.report.offMs)} — أضئها بعد دقيقة.",
                    Amber
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { BackgroundProbe.stop(context) }, modifier = Modifier.fillMaxWidth()) { Text("إيقاف الاختبار") }
            }
            else -> {
                val last = (p as? BackgroundProbe.State.Done)?.report ?: BackgroundWatch.Report.decode(vm.s.backgroundProbe)
                if (last != null) {
                    val v = BackgroundWatch.verdict(last)
                    ResultBox("آخر نتيجة: " + BackgroundWatch.describe(last) + ".", verdictColor(v))
                    val fix = fixFor(context, v, status)
                    if (fix != null) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(onClick = { system.open(fix) }, modifier = Modifier.fillMaxWidth()) { Text("افتح ما يصلحه") }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                FilledTonalButton(
                    onClick = { BackgroundProbe.start(context) },
                    enabled = job !is JobState.Running,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (last == null) "ابدأ الاختبار" else "أعد الاختبار") }
            }
        }
    }
    vm.backgroundStall?.let { r ->
        SettingsCard("آخر استخراج") {
            ResultBox(BackgroundWatch.describe(r) + ".", Bad)
            val fix = fixFor(context, BackgroundWatch.verdict(r, needOff = 20_000), status)
            if (fix != null) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = { system.open(fix) }, modifier = Modifier.fillMaxWidth()) { Text("افتح ما يصلحه") }
            }
        }
    }
}
