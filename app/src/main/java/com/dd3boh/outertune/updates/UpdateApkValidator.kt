package com.dd3boh.outertune.updates

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.dd3boh.outertune.BuildConfig
import java.io.File
import java.io.IOException
import java.security.MessageDigest

internal class UpdateDownloadException(message: String) : IOException(message)

/** 必须在 IO 线程执行；系统安装器仍负责最终的 APK 签名与覆盖安装校验。 */
internal object UpdateApkValidator {
    @Suppress("DEPRECATION")
    fun validate(context: Context, file: File, release: AppRelease, asset: AppReleaseAsset) {
        if (!file.isFile || file.length() != asset.size) {
            throw UpdateDownloadException("安装包不完整，请重新下载")
        }
        asset.sha256?.let { expected ->
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != expected) throw UpdateDownloadException("安装包校验失败，请重新下载")
        }
        val flags = signatureQueryFlags(Build.VERSION.SDK_INT)
        val manager = context.packageManager
        val archive = manager.getPackageArchiveInfo(file.absolutePath, flags)
            ?: throw UpdateDownloadException("安装包无法识别，请重新下载")
        val installed = manager.getPackageInfo(context.packageName, flags)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) archive.longVersionCode else archive.versionCode.toLong()
        if (archive.packageName != context.packageName) {
            throw UpdateDownloadException("安装包与当前应用不匹配，测试包不能直接升级为正式包")
        }
        if (normalizeVersion(archive.versionName.orEmpty()) != release.version || code != release.versionCode ||
            !release.isNewerThan(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toLong())
        ) {
            throw UpdateDownloadException("安装包版本不匹配，请重新检查更新")
        }
        when (compareSignatures(installed, archive)) {
            UpdateSignatureComparison.MATCH -> Unit
            UpdateSignatureComparison.MISMATCH ->
                throw UpdateDownloadException("安装包签名与当前应用不一致，无法覆盖安装")
            UpdateSignatureComparison.UNAVAILABLE ->
                throw UpdateDownloadException("无法读取可靠的应用签名信息，暂时无法验证覆盖安装")
        }
    }

    @Suppress("DEPRECATION")
    internal fun signatureQueryFlags(sdkInt: Int): Int =
        if (sdkInt >= Build.VERSION_CODES.P) {
            // AOSP Android 9/10 解析 APK 时仍靠 GET_SIGNATURES 触发证书收集，两个标志必须同时传入。
            PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        } else {
            PackageManager.GET_SIGNATURES
        }

    @Suppress("DEPRECATION")
    private fun compareSignatures(installed: PackageInfo, archive: PackageInfo): UpdateSignatureComparison {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // 旧接口在轮换后可能只返回最旧证书，现代数据缺失时不能据此放行。
            return compareUpdateSignatures(modernCertificates(installed), modernCertificates(archive))
        }
        val current = installed.signatures?.map { it.toCharsString() }?.toSet().orEmpty()
        val next = archive.signatures?.map { it.toCharsString() }?.toSet().orEmpty()
        return compareLegacyUpdateSignatures(current, next)
    }

    private fun modernCertificates(info: PackageInfo): UpdateSigningCertificates? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val signingInfo = info.signingInfo ?: return null
        return UpdateSigningCertificates(
            signers = signingInfo.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty(),
            hasMultipleSigners = signingInfo.hasMultipleSigners(),
            history = signingInfo.signingCertificateHistory?.map { it.toCharsString() }?.toSet().orEmpty(),
        )
    }
}
