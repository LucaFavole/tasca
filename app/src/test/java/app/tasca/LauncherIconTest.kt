package app.tasca

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The launcher icon has a background, a foreground and a monochrome layer for themed icons. PNGs of it in a round
 * mask at several sizes and themed are drawn only when asked for:
 * ./gradlew :app:testDebugUnitTest --tests app.tasca.LauncherIconTest -Pscreenshots=<folder>
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], qualifiers = "xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LauncherIconTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun icon() = context.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable

    @Test fun theIconHasABackgroundAForegroundAndAMonochromeLayer() {
        val icon = icon()
        assertNotNull(icon.background)
        assertNotNull(icon.foreground)
        assertNotNull(icon.monochrome)
    }

    @Test fun renderTheIcon() {
        val folder = System.getProperty("tasca.screenshots")
        assumeTrue("no screenshot folder given", folder != null)
        for (px in listOf(192, 144, 96, 48)) {
            draw(px) { icon().run { background.paint(it); foreground.paint(it) } }.save(File(folder, "launcher-$px.png"))
        }
        for ((name, plate, ink) in listOf(Triple("light", "#DCE3F9", "#1F2F52"), Triple("dark", "#2B3442", "#C9D6F2"))) {
            draw(144) { canvas ->
                canvas.drawColor(Color.parseColor(plate))
                icon().monochrome!!.mutate().apply { setTint(Color.parseColor(ink)) }.paint(canvas)
            }.save(File(folder, "launcher-themed-$name.png"))
        }
    }

    /** [px] wide for the 72 dp a launcher shows of the 108 dp layers, in a round mask. */
    private fun draw(px: Int, layers: (Canvas) -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.clipPath(Path().apply { addCircle(px / 2f, px / 2f, px / 2f, Path.Direction.CW) })
        val full = px * 108 / 72
        canvas.translate(-(full - px) / 2f, -(full - px) / 2f)
        layers(canvas)
        return bitmap
    }

    private fun Drawable.paint(canvas: Canvas) {
        val full = canvas.width * 108 / 72
        setBounds(0, 0, full, full)
        draw(canvas)
    }

    private fun Bitmap.save(file: File) {
        file.parentFile?.mkdirs()
        file.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
