package com.coblax.examlock

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec

internal val ExamQrPayload.requiresIssuer: Boolean
    get() = securityBypasses.isNotEmpty() || saveToDirectLink || appUpdateUrl.isNotBlank()

internal data class ReviewedExamQr(val payload: ExamQrPayload, val fingerprint: String?) {
    fun authorizedBy(trusted: String?): Boolean =
        !payload.requiresIssuer || (fingerprint != null && fingerprint == trusted)
}

internal object ExamQrIssuer {
    private const val Prefix = "CBXS1:"
    private const val Alias = "cbx.exam.issuer.v1"
    private const val Algorithm = "SHA256withECDSA"

    private fun prefs(context: Context) = context.getSharedPreferences("exam_issuer", Context.MODE_PRIVATE)
    fun trusted(context: Context): String? = prefs(context).getString("fingerprint", null)

    fun trust(context: Context, fingerprint: String?): Boolean =
        prefs(context).edit().putString("fingerprint", fingerprint).commit()

    @Synchronized
    fun issue(payload: ExamQrPayload): Pair<String, String> {
        // Called after one-shot admin verification.
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val entry = store.getEntry(Alias, null) as? KeyStore.PrivateKeyEntry
        val pair = if (entry != null) KeyPair(entry.certificate.publicKey, entry.privateKey) else {
            KeyPairGenerator.getInstance("EC", "AndroidKeyStore").run {
                initialize(KeyGenParameterSpec.Builder(Alias, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256).build())
                generateKeyPair()
            }
        }
        return sign(ExamQrCodec.encrypt(payload), pair) to fingerprint(pair.public.encoded)
    }

    private fun fingerprint(key: ByteArray) = MessageDigest.getInstance("SHA-256").digest(key)
        .joinToString("") { "%02X".format(it) }.chunked(8).joinToString(" ")

    internal fun sign(ciphertext: String, pair: KeyPair): String {
        val body = Prefix + ExamQrCodec.encodeBase64Url(pair.public.encoded) + "." + ciphertext
        val signature = Signature.getInstance(Algorithm).run {
            initSign(pair.private)
            update(body.toByteArray())
            sign()
        }
        return body + "." + ExamQrCodec.encodeBase64Url(signature)
    }

    fun read(raw: String): ReviewedExamQr {
        require(raw.length <= 8192)
        if (!raw.startsWith(Prefix)) return ReviewedExamQr(ExamQrCodec.decrypt(raw), null)
        val parts = raw.removePrefix(Prefix).split('.', limit = 3)
        require(parts.size == 3)
        val keyBytes = ExamQrCodec.decodeBase64Url(parts[0])
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(keyBytes))
        require(Signature.getInstance(Algorithm).run {
            initVerify(key)
            update(raw.substringBeforeLast('.').toByteArray())
            verify(ExamQrCodec.decodeBase64Url(parts[2]))
        })
        return ReviewedExamQr(ExamQrCodec.decrypt(parts[1]), fingerprint(keyBytes))
    }
}
