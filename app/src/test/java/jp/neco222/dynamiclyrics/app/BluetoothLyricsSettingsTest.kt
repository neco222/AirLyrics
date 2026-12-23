package jp.neco222.dynamiclyrics.app

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.widget.TextView
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.appcompat.widget.SwitchCompat
import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.core.prefs.prefs
import jp.neco222.dynamiclyrics.settings.store.BluetoothLyricsStore
import jp.neco222.dynamiclyrics.testutil.awaitUiCondition
import jp.neco222.dynamiclyrics.testutil.descendants
import jp.neco222.dynamiclyrics.ui.navigation.Page
import jp.neco222.dynamiclyrics.ui.navigation.SettingsSubPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BluetoothLyricsSettingsTest {
    private val connect = Manifest.permission.BLUETOOTH_CONNECT
    private val car = "A0:B1:C2:D3:E4:F5"
    private val headset = "10:20:30:40:50:60"

    @Test
    fun existingRestrictedRecipientsStayRestrictedWhenUpgrading() {
        val app = RuntimeEnvironment.getApplication()
        prefs(app, "bluetooth_lyrics").edit {
            putBoolean("enabled", true)
            putStringSet("devices", setOf(car))
        }
        val previous = BluetoothLyricsStore.filter(app)
        assertTrue(previous.allowList)
        assertTrue(previous.allows(car))
        assertFalse(previous.allows(headset))
        BluetoothLyricsStore.setAllowList(app, false)
        assertTrue(BluetoothLyricsStore.filter(app).selected.isEmpty())
        BluetoothLyricsStore.setDeviceSelected(app, headset, true)
        BluetoothLyricsStore.setAllowList(app, true)
        assertEquals(previous, BluetoothLyricsStore.filter(app))
        BluetoothLyricsStore.setDeviceSelected(app, car, false)
        assertFalse(BluetoothLyricsStore.filter(app).allows(car))
        BluetoothLyricsStore.setAllowList(app, false)
        assertEquals(setOf(headset), BluetoothLyricsStore.filter(app).selected)
    }

    @Test
    fun enabledByDefaultButRequestsOnlyConnectAfterExplicitPermissionClick() {
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(connect)
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            activity.pair(car to "Car")
            activity.openSystemSettings()
            assertTrue(activity.toggle().isChecked)
            assertTrue(BluetoothLyricsStore.isEnabled(activity))
            val defaults = BluetoothLyricsStore.filter(activity)
            assertFalse(defaults.allowList)
            assertTrue(defaults.allows(car))
            assertTrue(defaults.allows(headset))
            assertNotNull(activity.label(R.string.ui_bluetooth_allow))
            assertNull(shadowOf(activity).lastRequestedPermission)
            activity.toggle().performClick()
            assertFalse(BluetoothLyricsStore.isEnabled(activity))
            assertFalse(BluetoothLyricsStore.filter(activity).allows(car))
            assertNull(activity.label(R.string.ui_bluetooth_allow))
            assertTrue(activity.boxes().isEmpty())

            activity.toggle().performClick()
            assertTrue(BluetoothLyricsStore.isEnabled(activity))
            assertTrue(activity.boxes().isEmpty())
            assertNull(shadowOf(activity).lastRequestedPermission)
            activity.respondToPermission(granted = false)
            assertNotNull(activity.label(R.string.ui_bluetooth_allow))
            assertTrue(activity.boxes().isEmpty())
            assertTrue(BluetoothLyricsStore.filter(activity).selected.isEmpty())
        }
    }

    @Test
    fun grantShowsOptionsImmediatelyAndResumeRefreshesPairingsAndPermission() {
        val permissions = shadowOf(RuntimeEnvironment.getApplication())
        permissions.denyPermissions(connect)
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            activity.pair()
            activity.openSystemSettings()
            activity.respondToPermission(granted = true)
            awaitUiCondition { activity.label(R.string.ui_bluetooth_no_devices) != null }
            assertNull(activity.label(R.string.ui_bluetooth_allow))

            controller.pause()
            activity.pair(car to "Audio", headset to "Audio")
            controller.resume()
            awaitUiCondition { activity.boxes().size == 2 }
            assertEquals(2, activity.boxes().map { it.text.toString() }.distinct().size)
            activity.boxes().single { it.text.endsWith(car.takeLast(5)) }.performClick()
            assertEquals(setOf(car), BluetoothLyricsStore.filter(activity).selected)
            assertFalse(BluetoothLyricsStore.filter(activity).allows(car.lowercase()))
            assertTrue(BluetoothLyricsStore.filter(activity).allows(headset))

            controller.pause()
            permissions.denyPermissions(connect)
            controller.resume()
            awaitUiCondition { activity.label(R.string.ui_bluetooth_allow) != null }
            assertTrue(activity.boxes().isEmpty())
        }
    }

    @Test
    fun individualChoicesSurviveRecreationAndDisablingNotifiesRunningObservers() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(connect)
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            activity.pair(car to "Car", headset to "Headset")
            activity.openSystemSettings()
            requireNotNull(activity.label(R.string.ui_bluetooth_allow_list)).performClick()
            assertTrue(BluetoothLyricsStore.filter(activity).allowList)
            assertFalse(BluetoothLyricsStore.filter(activity).allows(car))
            assertNull(activity.label(R.string.ui_bluetooth_allow))
            assertEquals(2, activity.boxes().size)
            assertTrue(activity.boxes().none { it.isChecked })
            activity.box("Car").performClick()
            activity.box("Headset").performClick()
            assertEquals(setOf(car, headset), BluetoothLyricsStore.filter(activity).selected)
            activity.box("Headset").performClick()
            assertEquals(setOf(car), BluetoothLyricsStore.filter(activity).selected)
            assertTrue(BluetoothLyricsStore.filter(activity).allows(car.lowercase()))
            assertFalse(BluetoothLyricsStore.filter(activity).allows(headset))

            controller.recreate()
            val restored = controller.get()
            restored.openSystemSettings()
            assertTrue(restored.toggle().isChecked)
            assertTrue(BluetoothLyricsStore.filter(restored).allowList)
            assertNotNull(restored.label(R.string.ui_bluetooth_allow_list_hint))
            assertTrue(restored.box("Car").isChecked)
            assertFalse(restored.box("Headset").isChecked)

            val states = mutableListOf<Boolean>()
            BluetoothLyricsStore.observe { states += BluetoothLyricsStore.isEnabled(restored) }.use {
                restored.toggle().performClick()
                assertFalse(BluetoothLyricsStore.isEnabled(restored))
                assertTrue(restored.boxes().isEmpty())
                assertNull(restored.label(R.string.ui_bluetooth_devices))
                assertEquals(listOf(false), states)
            }
            restored.toggle().performClick()
            assertTrue(restored.box("Car").isChecked)
            assertFalse(restored.box("Headset").isChecked)
            assertEquals(listOf(false), states)
        }
    }

    @Test
    fun floatingTabReflectsAccessGrantedInAndroidSettingsAfterDenial() {
        val permissions = shadowOf(RuntimeEnvironment.getApplication())
        permissions.denyPermissions(connect)
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            activity.pair(car to "Car")
            activity.openFloatingSettings()
            assertTrue(activity.toggle().isChecked)
            assertNotNull(activity.label(R.string.ui_bluetooth_allow))
            assertNull(shadowOf(activity).lastRequestedPermission)
            assertTrue(activity.boxes().isEmpty())
            activity.respondToPermission(granted = false)
            assertNotNull(activity.label(R.string.ui_bluetooth_allow))
            assertTrue(activity.boxes().isEmpty())
            controller.pause()
            permissions.grantPermissions(connect)
            controller.resume()
            activity.awaitBluetoothCard()
            assertNull(activity.label(R.string.ui_bluetooth_allow))
            assertFalse(activity.box("Car").isChecked)
        }
    }

    @Test
    fun floatingTabWaitsForPermissionAndRefreshesTheWholeCardOnResume() {
        val permissions = shadowOf(RuntimeEnvironment.getApplication())
        permissions.denyPermissions(connect)
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            activity.pair(car to "Car")
            activity.openFloatingSettings()
            assertNull(shadowOf(activity).lastRequestedPermission)
            assertTrue(activity.boxes().isEmpty())
            activity.respondToPermission(granted = false)
            assertNotNull(activity.label(R.string.ui_bluetooth_allow))
            activity.respondToPermission(granted = true)
            assertTrue(activity.graph.uiHost.bluetoothLyricsState().hasPermission)
            assertEquals(listOf(car), activity.graph.uiHost.bluetoothLyricsState().devices.map { it.address })
            assertEquals(listOf("Car"), activity.boxes().map { it.text.toString() })
            assertNull(activity.label(R.string.ui_bluetooth_allow))
            activity.box("Car").performClick()

            controller.pause()
            BluetoothLyricsStore.setEnabled(activity, false)
            controller.resume()
            awaitUiCondition { !activity.toggle().isChecked && activity.boxes().isEmpty() }
            activity.toggle().performClick()
            assertTrue(activity.box("Car").isChecked)
            controller.pause()
            permissions.denyPermissions(connect)
            controller.resume()
            awaitUiCondition { activity.label(R.string.ui_bluetooth_allow) != null }
            assertTrue(activity.boxes().isEmpty())
            assertEquals(setOf(car), BluetoothLyricsStore.filter(activity).selected)
        }
    }

    @Test
    fun floatingAndSystemSettingsShareSelectionsAcrossTabChangesRotationAndRecreation() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(connect)
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            activity.pair(car to "Car", headset to "Headset")
            activity.openFloatingSettings()
            assertNotNull(activity.label(R.string.ui_bluetooth_block_list_hint))
            activity.box("Car").performClick()
            activity.openSystemSettings()
            assertTrue(activity.toggle().isChecked)
            assertTrue(activity.box("Car").isChecked)
            assertFalse(activity.box("Headset").isChecked)
            requireNotNull(activity.label(R.string.ui_bluetooth_allow_list)).performClick()
            assertNotNull(activity.label(R.string.ui_bluetooth_allow_list_hint))
            assertTrue(activity.boxes().none { it.isChecked })
            activity.box("Headset").performClick()
            activity.openFloatingSettings()
            assertNotNull(activity.label(R.string.ui_bluetooth_allow_list_hint))
            assertFalse(activity.box("Car").isChecked)
            assertTrue(activity.box("Headset").isChecked)

            controller.configurationChange(Configuration(activity.resources.configuration).apply {
                orientation = Configuration.ORIENTATION_LANDSCAPE
                screenWidthDp = 720
                screenHeightDp = 360
            })
            val rotated = controller.visible().get()
            assertEquals(Page.FLOATING, rotated.graph.uiHost.currentPage)
            rotated.awaitBluetoothCard()
            assertTrue(rotated.toggle().isChecked)
            assertFalse(rotated.box("Car").isChecked)
            assertTrue(rotated.box("Headset").isChecked)
            rotated.toggle().performClick()
            rotated.openSystemSettings()
            assertFalse(rotated.toggle().isChecked)
            assertTrue(rotated.boxes().isEmpty())
            rotated.toggle().performClick()
            controller.recreate()
            val restored = controller.get()
            restored.openFloatingSettings()
            assertTrue(restored.toggle().isChecked)
            assertTrue(restored.box("Headset").isChecked)
            assertFalse(restored.box("Car").isChecked)
            assertEquals(setOf(headset), BluetoothLyricsStore.filter(restored).selected)
            requireNotNull(restored.label(R.string.ui_bluetooth_block_list)).performClick()
            assertNotNull(restored.label(R.string.ui_bluetooth_block_list_hint))
            assertTrue(restored.box("Car").isChecked)
            assertFalse(restored.box("Headset").isChecked)
            assertEquals(setOf(car), BluetoothLyricsStore.filter(restored).selected)
            requireNotNull(restored.label(R.string.ui_bluetooth_allow_list)).performClick()
            assertFalse(restored.box("Car").isChecked)
            assertTrue(restored.box("Headset").isChecked)
        }
    }

    private fun MainActivity.openFloatingSettings() {
        graph.viewModel.selectPage(Page.FLOATING)
        awaitBluetoothCard()
    }

    private fun MainActivity.openSystemSettings() {
        graph.viewModel.selectPage(Page.SETTINGS)
        graph.viewModel.openSettingsSubPage(SettingsSubPage.SYSTEM)
        awaitBluetoothCard()
    }

    private fun MainActivity.awaitBluetoothCard() {
        // The outgoing page may still have an identically labelled switch during the transition.
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertTrue("Expected Bluetooth switch in ${graph.uiHost.currentPage}",
            label(R.string.ui_bluetooth_lyrics) is SwitchCompat)
    }

    private fun MainActivity.label(resource: Int): TextView? =
        descendants(window.decorView).filterIsInstance<TextView>()
            .firstOrNull { it.isShown && it.text.toString() == getString(resource) }

    private fun MainActivity.toggle() = label(R.string.ui_bluetooth_lyrics) as SwitchCompat

    private fun MainActivity.boxes() =
        descendants(window.decorView).filterIsInstance<AppCompatCheckBox>().filter { it.isShown }

    private fun MainActivity.box(name: String) = boxes().single { it.text.toString() == name }

    private fun MainActivity.pair(vararg devices: Pair<String, String>) {
        val adapter = requireNotNull(getSystemService(BluetoothManager::class.java)?.adapter)
        val bluetooth = shadowOf(adapter)
        bluetooth.setState(BluetoothAdapter.STATE_ON)
        bluetooth.setBondedDevices(devices.map { (address, name) ->
            adapter.getRemoteDevice(address).also { shadowOf(it).setName(name) }
        }.toSet())
    }

    private fun MainActivity.respondToPermission(granted: Boolean) {
        requireNotNull(label(R.string.ui_bluetooth_allow)).performClick()
        val shadow = shadowOf(this)
        val request = requireNotNull(shadow.lastRequestedPermission)
        val launch = requireNotNull(shadow.nextStartedActivityForResult)
        assertEquals(request.requestCode, launch.requestCode)
        assertEquals(listOf(connect), request.requestedPermissions.toList())
        if (granted) shadowOf(application).grantPermissions(connect)
        val result = if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        // Deliver through Activity so Android also clears the outstanding permission request.
        // Calling onRequestPermissionsResult directly makes a second request look concurrent.
        shadow.receiveResult(launch.intent, Activity.RESULT_OK, Intent()
            .putExtra("android.content.pm.extra.REQUEST_PERMISSIONS_NAMES", request.requestedPermissions)
            .putExtra("android.content.pm.extra.REQUEST_PERMISSIONS_RESULTS", intArrayOf(result)))
        // The replacement views attach on the next layout frame under a paused Robolectric looper.
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
    }
}
