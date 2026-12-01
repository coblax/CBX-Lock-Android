package com.coblax.examlock

import com.android.apksig.ApkVerifier
import java.io.File

internal object PlayApkIntegrity {
    // SHA-256 of the verified Play source stamp on the first distributed CBX bundle.
    private const val playStampSha256 = "3257D599A49D2C961A471CA9843F59D341A405884583FC087DF4237B733BBD6D"

    private data class VerifiedApk(
        val path: File,
        val size: Long,
        val modified: Long,
        val dexHash: String,
        val releasePin: String,
        val sdk: Int
    )

    // Only reuse a successful verification while the installed file and freshly read DEX match.
    @Volatile private var verifiedApk: VerifiedApk? = null

    fun verify(apk: File, dexHash: String, releasePin: String, sdk: Int): Boolean {
        if (releasePin.isBlank()) return false
        val candidate = VerifiedApk(apk, apk.length(), apk.lastModified(), dexHash, releasePin, sdk)
        if (candidate == verifiedApk) return true
        val verified = try {
            val result = ApkVerifier.Builder(apk)
                .setMinCheckedPlatformVersion(sdk)
                .setMaxCheckedPlatformVersion(sdk)
                .build().verify()
            val signer = result.signerCertificates.singleOrNull() ?: return false
            val stamp = result.sourceStampInfo?.certificate ?: return false
            val signerDigest = normalizeFingerprint(FingerprintGenerator.sha256Fingerprint(signer.encoded))
            val stampDigest = normalizeFingerprint(FingerprintGenerator.sha256Fingerprint(stamp.encoded))
            val signedContents = result.isVerifiedUsingV2Scheme || result.isVerifiedUsingV3Scheme ||
                result.isVerifiedUsingV31Scheme
            result.isVerified && signedContents && result.isSourceStampVerified &&
                signerDigest == normalizeFingerprint(releasePin) && stampDigest == playStampSha256
        } catch (_: Exception) {
            false
        } catch (_: LinkageError) {
            false
        }
        if (verified) verifiedApk = candidate
        return verified
    }
}
