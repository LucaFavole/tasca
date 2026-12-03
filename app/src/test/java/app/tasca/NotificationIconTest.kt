package app.tasca

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The status-bar icon is white on transparent, as Android requires, since the system tints it. PNGs of it on a light
 * and a dark status bar are drawn only when asked for:
 * ./gradlew :app:testDebugUnitTest --tests app.tasca.NotificationIconTest -Pscreenshots=<folder>
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotificationIconTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun theIconIsAWhiteShapeOnTransparent() {
        val px = 72
        val pixels = IntArray(px * px).also { draw(px, null).getPixels(it, 0, px, 0, 0, px, px) }
        val painted = pixels.filter { Color.alpha(it) > 0 }
        assertTrue("draws a shape, not a speck", painted.size > pixels.size / 4)
        assertTrue("draws a shape, not a block", painted.size < pixels.size * 3 / 4)
        val corners = listOf(0, px - 1, px * (px - 1), px * px - 1)
        assertTrue("transparent corners", corners.all { Color.alpha(pixels[it]) == 0 })
        assertTrue("only white", painted.all { Color.red(it) >= 250 && Color.green(it) >= 250 && Color.blue(it) >= 250 })
    }

    @Test fun renderTheIcon() {
        val folder = System.getProperty("tasca.screenshots")
        assumeTrue("no screenshot folder given", folder != null)
        for ((name, bar, ink) in listOf(Triple("light", "#F1F1F1", "#1C1B1F"), Triple("dark", "#1C1B1F", "#FFFFFF"))) {
            for (px in listOf(72, 48)) {
                val png = draw(px, Color.parseColor(bar) to Color.parseColor(ink))
                val file = File(folder, "notification-$name-$px.png").apply { parentFile?.mkdirs() }
                file.outputStream().use { png.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    /** The icon at [px] for its 24 dp, as it is or tinted on a status bar given as (bar, ink). */
    private fun draw(px: Int, colours: Pair<Int, Int>?): Bitmap {
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val icon = context.getDrawable(R.drawable.ic_notification)!!.mutate()
        if (colours != null) {
            canvas.drawColor(colours.first)
            icon.setTint(colours.second)
        }
        icon.setBounds(0, 0, px, px)
        icon.draw(canvas)
        return bitmap
    }
}
