package app.tillroll.updater

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.io.File
import java.security.PublicKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * Certificates that signed this app. They are the trust root for downloaded rules (ADR 0141) and must match the
 * downloaded APK's: no key is embedded in the code, and debug, throwaway and release builds each trust their own.
 */
internal fun ownSignatures(context: Context): List<Signature> =
    signaturesOf(packageInfo(context.packageManager, null, context.packageName))

internal fun ownPublicKeys(context: Context): List<PublicKey> =
    ownSignatures(context).map { sig ->
        val cf = CertificateFactory.getInstance("X.509")
        (cf.generateCertificate(sig.toByteArray().inputStream()) as X509Certificate).publicKey
    }

/**
 * Checks the downloaded [apk] before the system installer sees it: same package, a higher versionCode, and the
 * same signers. Android enforces the signer match too; checking first means a bad APK is deleted with a clear
 * message instead of failing inside the installer.
 */
internal fun checkApk(
    context: Context,
    apk: File,
    expectedVersionCode: Long,
) {
    val pm = context.packageManager
    val info = packageInfo(pm, apk, null) ?: throw UpdateRejected("not an APK")
    if (info.packageName != context.packageName) throw UpdateRejected("APK is ${info.packageName}")
    val code = info.longVersionCodeCompat()
    if (code != expectedVersionCode) throw UpdateRejected("APK versionCode $code, expected $expectedVersionCode")
    if (code <= installedVersionCode(context)) throw UpdateRejected("APK versionCode $code is not newer")
    val theirs = signaturesOf(info).toSet()
    if (theirs.isEmpty() || theirs != ownSignatures(context).toSet()) throw UpdateRejected("APK has other signers")
}

internal fun installedVersionCode(context: Context): Long =
    packageInfo(context.packageManager, null, context.packageName)!!.longVersionCodeCompat()

internal fun installedVersionName(context: Context): String =
    packageInfo(context.packageManager, null, context.packageName)!!.versionName ?: "?"

@SuppressLint("PackageManagerGetSignatures") // Own package or an APK we are about to install: no spoofing risk.
@Suppress("DEPRECATION")
private fun packageInfo(
    pm: PackageManager,
    apk: File?,
    packageName: String?,
): PackageInfo? {
    // Both flags on API 28+: if an archive comes back without signingInfo, signaturesOf uses the old field.
    val flags =
        if (Build.VERSION.SDK_INT >= 28) {
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        } else {
            PackageManager.GET_SIGNATURES
        }
    return if (apk != null) pm.getPackageArchiveInfo(apk.path, flags) else pm.getPackageInfo(packageName!!, flags)
}

@Suppress("DEPRECATION")
private fun signaturesOf(info: PackageInfo?): List<Signature> {
    if (info == null) return emptyList()
    val signers = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else null
    return (signers ?: info.signatures)?.toList().orEmpty()
}

@Suppress("DEPRECATION")
private fun PackageInfo.longVersionCodeCompat(): Long =
    if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()
