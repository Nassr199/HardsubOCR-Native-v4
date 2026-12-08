package com.abdulrahman.hardsubocr

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.abdulrahman.hardsubocr.core.SubEntry
import com.abdulrahman.hardsubocr.ui.MpvPlayer
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 3.0.28: the editor's mpv player on a real Android (an emulator in CI, workflow "mpv check"): it
 * starts, opens a real video (Big Buck Bunny, Blender Foundation, CC BY 3.0, pushed into the app's
 * files by the workflow), plays it, and draws an Arabic subtitle line through libass. The screen is
 * saved for a person to look at; the numbers go to a text file.
 */
@RunWith(AndroidJUnit4::class)
class MpvSmokeTest {
    @Test
    fun plays_a_video_with_an_arabic_line() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val video = File(ctx.filesDir, "clip.mp4")
        val report = StringBuilder()
        assertTrue("no clip pushed", video.exists())
        var player: MpvPlayer? = null
        val scenario = ActivityScenario.launch(ComponentActivity::class.java)
        try {
            scenario.onActivity { act ->
                val (p, why) = MpvPlayer.create(act)
                report.append("create: ").append(why ?: "ok").append('\n')
                player = p ?: return@onActivity
                val view = TextureView(act)
                view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                        p.attach(Surface(st)); p.resize(w, h)
                    }
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = p.resize(w, h)
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { p.detach(); return true }
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
                act.setContentView(view)
                p.load(Uri.fromFile(video))
                p.showSubtitle(
                    listOf(
                        SubEntry(0, 30_000, "اتساءل .. اذا كانت رون تشان ستسعد ."),
                        SubEntry(30_000, 60_000, "- هل أنت بخير؟\n- نعم، أنا بخير.")
                    )
                )
            }
            assertNotNull("mpv did not start: $report", player)
            val p = player!!
            // loaded, then playing for a while
            var waited = 0
            while (!p.loaded && waited < 30_000) { Thread.sleep(200); waited += 200 }
            report.append("loaded: ").append(p.loaded).append(" after ").append(waited).append(" ms; error: ").append(p.error).append('\n')
            // into the clip (12 s, or its middle when shorter), then playing on
            val target = if (p.duration > 20.0) 12.0 else p.duration / 2
            inst.runOnMainSync { p.seek(target); p.togglePause() }
            waited = 0
            while (p.position < target + 1.5 && waited < 30_000) { Thread.sleep(200); waited += 200 }
            report.append("position: ").append(p.position).append(" duration: ").append(p.duration).append(" paused: ").append(p.paused).append('\n')
            inst.runOnMainSync { p.pause() }
            Thread.sleep(1500)
            val shot: Bitmap? = inst.uiAutomation.takeScreenshot()
            if (shot != null) File(ctx.filesDir, "mpv_shot.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            report.append("screenshot: ").append(shot != null).append('\n')
            File(ctx.filesDir, "mpv_result.txt").writeText(report.toString())
            assertTrue("not loaded: $report", p.loaded)
            assertTrue("did not play: $report", p.position >= target + 1.0)
        } finally {
            File(ctx.filesDir, "mpv_result.txt").writeText(report.toString())
            inst.runOnMainSync { player?.release() }
            scenario.close()
        }
    }
}
