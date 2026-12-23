package jp.neco222.dynamiclyrics.discord

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DiscordCredentialsTest {
    private lateinit var context: Context
    private lateinit var key: SecretKey
    private val file get() = File(context.noBackupFilesDir, "discord-session")

    private fun credentials() = DiscordCredentials(context) { key }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        credentials().erase()
    }

    @After
    fun tearDown() {
        credentials().erase()
    }

    @Test
    fun tokenIsEncryptedOutsideBackupsAndCanBeReadByANewInstance() {
        val token = "dr_" + "a1".repeat(32)
        val store = credentials()
        assertNull(store.read())
        store.save(token)

        assertTrue(file.isFile)
        val encrypted = file.readBytes()
        assertFalse(encrypted.toString(Charsets.ISO_8859_1).contains(token))
        assertTrue(context.getSharedPreferences("discord", Context.MODE_PRIVATE).all.isEmpty())
        assertEquals(token, credentials().read())

        credentials().save(token)
        assertFalse(encrypted.contentEquals(file.readBytes()))
        assertEquals(token, store.read())
    }

    @Test
    fun replacementAndRepeatedEraseApplyToAllInstances() {
        val first = credentials()
        val second = credentials()
        first.save("dr_legacy_synthetic")
        second.save("dr_test_replacement")
        assertEquals("dr_test_replacement", first.read())
        assertFalse(file.readText(Charsets.ISO_8859_1).contains("dr_test_replacement"))
        first.erase()
        second.erase()
        assertFalse(file.exists())
        assertNull(first.read())
        assertNull(credentials().read())
    }

    @Test
    fun invalidCredentialsNeverOverwriteThePreviousToken() {
        val store = credentials()
        val valid = "x".repeat(4096)
        store.save(valid)
        for (bad in listOf("", "a b", "dr_test\r\nInjected", "非ASCII", valid + "x")) {
            assertFalse(DiscordCredentials.isRecoveryToken(bad))
            assertThrows(IllegalArgumentException::class.java) { store.save(bad) }
        }
        assertEquals(valid, store.read())
    }
}
