package app.tasca

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Open Settings, under the daily reminder while notifications are blocked, opens the page that lets the reminder through. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
class NotificationSettingsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Before fun grantThePermission() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** What Open Settings starts, from an activity, as the screen's context is one. */
    private fun opened(): Intent {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        Reminder.openSettings(activity)
        return shadowOf(activity).nextStartedActivity
    }

    @Test fun tascasNotificationsTurnedOffOpenTascasNotificationSettings() {
        shadowOf(manager).setNotificationsEnabled(false)
        val page = opened()
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, page.action)
        assertEquals(context.packageName, page.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    @Test fun onlyTheRemindersChannelBlockedOpensThatChannel() {
        manager.createNotificationChannel(NotificationChannel(Reminder.CHANNEL, "Daily reminder", NotificationManager.IMPORTANCE_NONE))
        val page = opened()
        assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, page.action)
        assertEquals(Reminder.CHANNEL, page.getStringExtra(Settings.EXTRA_CHANNEL_ID))
        assertEquals(context.packageName, page.getStringExtra(Settings.EXTRA_APP_PACKAGE))

        // With Tasca's notifications also off, the channel's page couldn't help: Tasca's own opens.
        shadowOf(manager).setNotificationsEnabled(false)
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, opened().action)
    }
}
