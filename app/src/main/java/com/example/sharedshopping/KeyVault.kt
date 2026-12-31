package com.example.sharedshopping

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val GCM_IV_BYTES = 12
private const val GCM_TAG_BITS = 128
private const val TOKEN_KEY_ALIAS = "shopping_sync_token_v1"

internal interface TokenStore {
    fun seal(raw: String): String
    fun open(sealed: String): String
}
internal class KeyVault : TokenStore {
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = TOKEN_KEY_ALIAS
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(
                        KeyProperties.BLOCK_MODE_GCM
                    ).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
            )
        }.generateKey()
    }
    override fun seal(raw: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(c.iv + c.doFinal(raw.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }
    override fun open(sealed: String): String {
        val b = Base64.decode(sealed, Base64.NO_WRAP)
        require(b.size > GCM_IV_BYTES)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(GCM_TAG_BITS, b.copyOfRange(0, GCM_IV_BYTES)))
        return String(c.doFinal(b.copyOfRange(GCM_IV_BYTES, b.size)), Charsets.UTF_8)
    }
}
