package app.materialbox.books.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Locks what only this phone may read. */
interface Locker { fun lock(text: String): String; /** Null when it was locked elsewhere, or the key is gone. */ fun open(locked: String): String? }

/** With a key that never leaves the phone's own key store. */
class PhoneLocker(private val name: String) : Locker {
    private fun key(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        return store.getKey(name, null) as? SecretKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
            init(KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()); generateKey()
        }
    }
    override fun lock(text: String): String { val c = Cipher.getInstance(HOW).apply { init(Cipher.ENCRYPT_MODE, key()) }; val all = c.doFinal(text.toByteArray()); return Base64.getEncoder().encodeToString(c.iv + all) }
    override fun open(locked: String): String? = runCatching { val all = Base64.getDecoder().decode(locked); Cipher.getInstance(HOW).run { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, IV)); String(doFinal(all, IV, all.size - IV)) } }.getOrNull()
    private companion object { const val STORE = "AndroidKeyStore"; const val HOW = "AES/GCM/NoPadding"; const val IV = 12 }
}
