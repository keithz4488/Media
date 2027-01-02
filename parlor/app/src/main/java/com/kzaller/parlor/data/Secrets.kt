package com.kzaller.parlor.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps the Discord bot's token, locked with a key that never leaves this phone's secure hardware. */
open class Secrets(context: Context) {
    private val store = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    open var token: String?
        get() = runCatching {
            val (iv, body) = store.getString("token", null)!!.split(' ').map { Base64.decode(it, Base64.NO_WRAP) }
            String(Cipher.getInstance(KIND).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }.doFinal(body))
        }.getOrNull()
        set(v) {
            if (v == null) return store.edit { remove("token") }
            val c = Cipher.getInstance(KIND).apply { init(Cipher.ENCRYPT_MODE, key()) }
            val locked = c.doFinal(v.toByteArray())
            store.edit { putString("token", listOf(c.iv, locked).joinToString(" ") { Base64.encodeToString(it, Base64.NO_WRAP) }) }
        }

    private fun key(): SecretKey {
        val keys = KeyStore.getInstance(PLACE).apply { load(null) }
        (keys.getKey(NAME, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PLACE).apply {
            init(
                KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
        }.generateKey()
    }

    private companion object {
        const val PLACE = "AndroidKeyStore"
        const val NAME = "textris"
        const val KIND = "AES/GCM/NoPadding"
    }
}
