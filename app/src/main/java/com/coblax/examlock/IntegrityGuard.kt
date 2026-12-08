package com.coblax.examlock

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import com.coblax.examlock.nativebridge.NativeBridgeBackendMode
import com.coblax.examlock.nativebridge.NativeBridgeTestControl
import com.coblax.examlock.nativebridge.NativeSecurityBridge
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile


data class IntegrityCheckResult(
    val ok: Boolean,
    val issues: List<String>,
    val details: String,
    val currentFingerprint: String,
    val expectedDexHash: String,
    val actualDexHash: String
)

object IntegrityGuard {
    private val extraHookClassesObfuscated = listOf(
        "FxZdARwRBV0SHRcBHBoXXQsDHAAWF10rAxwAFhcxARoXFBY=",  // de.robv.android.xposed.XposedBridge
        "FxZdARwRBV0SHRcBHBoXXQsDHAAWF10rMCw+FgcbHBc7HBwY",  // de.robv.android.xposed.XC_MethodHook
        "EBweXQASBgEaGF0ABhEABwESBxZdIAYRAAcBEgcWOxwcGBYB",  // com.saurik.substrate.SubstrateHooker
        "HAEUXR8AAxwAFhddHwADF10QHAEWXT4SGh0=",  // org.lsposed.lspd.core.Main
        "HAEUXR8AAxwAFhddHwADF10dEgcaBRYRARoXFBZdPwADPRIHGgUW",  // org.lsposed.lspd.nativebridge.LspNative
        "HAEUXR8AAxwAFhddHwADF10AFgEFGhAWXT8gIyAKAAcWHiAWAQUWAQ==",  // org.lsposed.lspd.service.LSPSystemServer
        "GhxdFBoHGwYRXR8AAxwAFhddHwADF10dEgcaBRYRARoXFBZdPwADPRIHGgUWMQEaFxQW",  // io.github.lsposed.lspd.nativebridge.LspNativeBridge
        "GhxdFBoHGwYRXR8aEQsDHAAWF10SAxpdKwMcABYXOh0HFgEVEhAW",  // io.github.libxposed.api.XposedInterface
        "GhxdFBoHGwYRXR8aEQsDHAAWF10SAxpdKwMcABYXPhwXBh8W"  // io.github.libxposed.api.XposedModule
    )

    private val extraHookClasses: List<String> by lazy {
        extraHookClassesObfuscated.map { RuntimeStringDecoder.decodeBase64Xor(it) }
    }

    fun expectedDexHash(context: Context): String {
        val assetHash = runCatching {
            context.assets.open("dex.sha256").bufferedReader().use { it.readText() }
        }.getOrDefault("")
        return assetHash.replace(" ", "").trim().uppercase(Locale.US)
    }

    /**
     * What the DEX hash comparison concluded.
     *
     * [issue] is an enforced tamper signal; [unreadable] means the check could not run
     * and is reported without blocking.
     */
    internal data class DexHashVerdict(
        val issue: String?,
        val unreadable: Boolean,
        val verifiedPlayApk: Boolean = false
    )

    /**
     * A blank comparison used to be skipped silently, so the cheapest way past this
     * guard was to delete assets/dex.sha256 rather than recompute it. Every release
     * build ships that asset, so a blank reference means it was stripped — that is
     * tampering and it is enforced. Debug builds never get the asset, hence
     * [enforceMissingReference].
     *
     * A blank *actual* hash is the opposite situation: our own reader failed, which
     * says nothing about the APK. Briefly enforcing that refused the exam outright on
     * devices where the reader could not complete, so it is recorded and never blocks.
     */
    internal fun resolveDexHashVerdict(
        expectedHash: String,
        actualHash: String,
        enforceMissingReference: Boolean,
        verifyPlayApk: () -> Boolean = { false }
    ): DexHashVerdict = when {
        expectedHash.isBlank() -> DexHashVerdict(
            issue = "dex_hash_reference_missing".takeIf { enforceMissingReference },
            unreadable = false
        )
        actualHash.isBlank() -> DexHashVerdict(issue = null, unreadable = true)
        expectedHash == actualHash -> DexHashVerdict(issue = null, unreadable = false)
        verifyPlayApk() -> DexHashVerdict(issue = null, unreadable = false, verifiedPlayApk = true)
        else -> DexHashVerdict(issue = "dex_hash_mismatch", unreadable = false)
    }

    /**
     * System build properties, reported but not counted as APK tampering. They describe the
     * phone, not this APK: test-keys ships on genuine budget ROMs, ro.adb.secure=0 on some
     * stock ROMs, and root detection already weighs every one of them with corroboration.
     * Counting them here refused those phones as "APK integrity failed" anyway.
     */
    internal fun resolveSystemPropertyNotes(
        debuggable: String,
        secure: String,
        adbSecure: String,
        buildTags: String
    ): List<String> = buildList {
        if (debuggable == "1") add("sysprop_debuggable")
        if (secure == "0") add("sysprop_secure")
        if (adbSecure == "0") add("sysprop_adb_secure")
        if (buildTags.contains("test-keys")) add("test_keys")
    }

    fun check(context: Context, baselineFingerprint: String?): IntegrityCheckResult {
        val issues = mutableListOf<String>()
        val expectedHash = expectedDexHash(context)
        val actualHash = readDexHash(context).ifBlank { readDexHashKotlin(context.packageCodePath) }
            .replace(" ", "")
            .uppercase(Locale.US)

        val dexHashVerdict = resolveDexHashVerdict(
            expectedHash = expectedHash,
            actualHash = actualHash,
            enforceMissingReference = !BuildConfig.DEBUG
        ) {
            !BuildConfig.DEBUG && PlayApkIntegrity.verify(
                File(context.packageCodePath), actualHash, SecureStrings.signingFingerprintRelease,
                Build.VERSION.SDK_INT
            )
        }
        dexHashVerdict.issue?.let { issue -> issues.add(issue) }
        val dexHashUnreadable = dexHashVerdict.unreadable

        val currentFingerprint = readSigningFingerprint(context)
        if (!baselineFingerprint.isNullOrBlank() &&
            currentFingerprint.isNotBlank() &&
            !currentFingerprint.equals(baselineFingerprint, ignoreCase = true)
        ) {
            issues.add("signature_changed")
        }

        val debuggable = getSystemProperty("ro.debuggable")
        val secure = getSystemProperty("ro.secure")
        val adbSecure = getSystemProperty("ro.adb.secure")
        val systemNotes = resolveSystemPropertyNotes(
            debuggable = debuggable,
            secure = secure,
            adbSecure = adbSecure,
            buildTags = Build.TAGS.orEmpty()
        )

        if (hasHookClasses(context)) {
            issues.add("hook_class")
        }

        val detailSummary = buildString {
            if (issues.isEmpty()) {
                append("ok")
                if (dexHashVerdict.verifiedPlayApk) append(" | play_apk_verified")
                // Carried so an admin can see the hash check did not run, without it
                // counting as an issue and refusing the exam.
                if (dexHashUnreadable) append(" | dex_hash_unreadable")
                if (systemNotes.isNotEmpty()) append(" | system_notes=").append(systemNotes.joinToString())
                return@buildString
            }
            append("issues=").append(issues.joinToString())
            if (dexHashUnreadable) append(" | dex_hash_unreadable")
            if (systemNotes.isNotEmpty()) append(" | system_notes=").append(systemNotes.joinToString())
            if (issues.any { it.startsWith("dex_hash_") }) {
                append(" | dex=").append(shorten(actualHash))
                append("/exp=").append(shorten(expectedHash))
            }
            if (issues.contains("signature_changed")) {
                append(" | sig=").append(shorten(currentFingerprint))
                append("/base=").append(shorten(baselineFingerprint.orEmpty()))
            }
            if (systemNotes.isNotEmpty()) {
                append(" | props=")
                append("dbg=").append(debuggable.ifBlank { "-" })
                append(",sec=").append(secure.ifBlank { "-" })
                append(",adb=").append(adbSecure.ifBlank { "-" })
                append(",tags=").append(Build.TAGS?.ifBlank { "-" } ?: "-")
            }
        }

        return IntegrityCheckResult(
            ok = issues.isEmpty(),
            issues = issues,
            details = detailSummary,
            currentFingerprint = currentFingerprint,
            expectedDexHash = expectedHash,
            actualDexHash = actualHash
        )
    }

    internal object ParityAccess {
        fun readDexHashWithBackend(
            context: Context,
            backendMode: NativeBridgeBackendMode
        ): String = NativeBridgeTestControl.withBackendMode(backendMode) {
            readDexHash(context)
        }

        fun readDexHashReference(context: Context): String {
            val apkPath = context.packageCodePath
            if (apkPath.isNullOrBlank()) return ""
            return readDexHashKotlin(apkPath)
        }

        fun getSystemPropertyWithBackend(
            key: String,
            backendMode: NativeBridgeBackendMode
        ): String = NativeBridgeTestControl.withBackendMode(backendMode) {
            getSystemProperty(key)
        }

        fun getSystemPropertyReference(key: String): String = getSystemPropertyKotlin(key)

        fun checkWithBackend(
            context: Context,
            baselineFingerprint: String?,
            backendMode: NativeBridgeBackendMode
        ): IntegrityCheckResult = NativeBridgeTestControl.withBackendMode(backendMode) {
            check(context, baselineFingerprint)
        }
    }

    private fun readDexHash(context: Context): String {
        val apkPath = context.packageCodePath
        if (apkPath.isNullOrBlank()) return ""
        return NativeSecurityBridge.readDexHash(apkPath) {
            readDexHashKotlin(apkPath)
        }
    }

    private fun readDexHashKotlin(apkPath: String): String {
        return runCatching {
            ZipFile(File(apkPath)).use { zip ->
                val dexEntries = zip.entries().asSequence()
                    .filter { it.name.endsWith(".dex") }
                    .sortedBy { it.name }
                    .toList()
                if (dexEntries.isEmpty()) return@use ""

                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(8 * 1024)
                dexEntries.forEach { entry ->
                    zip.getInputStream(entry).use { input ->
                        var read = input.read(buffer)
                        while (read > 0) {
                            digest.update(buffer, 0, read)
                            read = input.read(buffer)
                        }
                    }
                }
                digest.digest().joinToString("") { byte -> "%02X".format(byte) }
            }
        }.getOrDefault("")
    }

    private fun readSigningFingerprint(context: Context): String {
        val packageInfo = PackageResolver.resolve(context)
        val certificateBytes = packageInfo?.let { CertificateReader.readPrimaryCertificate(it) }
        return certificateBytes?.let { FingerprintGenerator.sha256Fingerprint(it) }.orEmpty()
            .ifBlank { "-" }
    }

    private fun hasHookClasses(context: Context): Boolean {
        val loader = context.classLoader
        return extraHookClasses.any { name ->
            runCatching { Class.forName(name, false, loader) }.isSuccess
        }
    }

    private fun shorten(value: String): String {
        val clean = value.trim()
        if (clean.length <= 10) return clean
        return clean.take(6) + ".." + clean.takeLast(4)
    }

    @SuppressLint("PrivateApi")
    private fun getSystemProperty(key: String): String {
        return NativeSecurityBridge.getSystemProperty(key) {
            getSystemPropertyKotlin(key)
        }
    }

    @SuppressLint("PrivateApi")
    private fun getSystemPropertyKotlin(key: String): String {
        return runCatching {
            val systemProperties = Class.forName("android.os.SystemProperties")
            val getMethod = systemProperties.getMethod("get", String::class.java, String::class.java)
            (getMethod.invoke(null, key, "") as? String).orEmpty()
        }.getOrDefault("")
    }
}
