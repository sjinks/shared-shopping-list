package com.example.sharedshopping

import java.security.MessageDigest
import java.security.SecureRandom

private const val TOKEN_BYTES = 32
private const val UNSIGNED_BYTE_MASK = 0xff
private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and UNSIGNED_BYTE_MASK) }

internal class PendingPilotPair(val key: String, val token: String)

/**
 * Keep the same device credential across a lost pairing response or process restart.
 * The server can acknowledge an already-created device without consuming another
 * invitation or leaving an inaccessible owner household.
 */
internal class PilotPairing(private val dao: ShoppingDao, private val vault: TokenStore) {
    suspend fun prepare(endpoint: String, invite: String?): PendingPilotPair {
        val fingerprint = MessageDigest.getInstance("SHA-256")
            .digest((endpoint + "\n" + invite.orEmpty()).toByteArray(Charsets.UTF_8))
            .hex()
        val key = "pilot_pair_$fingerprint"
        val previous = dao.meta(key)
        val token = if (previous != null) {
            vault.open(previous.value)
        } else {
            ByteArray(TOKEN_BYTES).apply { SecureRandom().nextBytes(this) }.hex().also {
                dao.putMeta(MetaRow(key, vault.seal(it)))
            }
        }
        return PendingPilotPair(key, token)
    }
}
