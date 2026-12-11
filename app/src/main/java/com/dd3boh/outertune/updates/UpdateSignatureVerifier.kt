package com.dd3boh.outertune.updates

/** 仅接收系统解析的证书，不从下载元数据或 APK 自定义字段推断签名。 */
internal data class UpdateSigningCertificates(
    val signers: Set<String>,
    val hasMultipleSigners: Boolean = false,
    val history: Set<String> = emptySet(),
)

internal enum class UpdateSignatureComparison {
    MATCH,
    MISMATCH,
    UNAVAILABLE,
}

/** Android P 及以上只比较现代签名数据；缺失时拒绝，不回退到旧证书。 */
internal fun compareUpdateSignatures(
    installed: UpdateSigningCertificates?,
    archive: UpdateSigningCertificates?,
): UpdateSignatureComparison {
    if (installed == null || archive == null ||
        !installed.hasReliableCurrentSigners() || !archive.hasReliableCurrentSigners()
    ) {
        return UpdateSignatureComparison.UNAVAILABLE
    }
    // 当前证书相同已足够证明兼容，不要求设备额外提供签名历史。
    if (installed.signers == archive.signers) return UpdateSignatureComparison.MATCH
    if (installed.hasMultipleSigners || archive.hasMultipleSigners) return UpdateSignatureComparison.MISMATCH

    // 只认可新 APK 的系统可信轮换历史，且历史必须包含它自己的当前证书。
    if (archive.history.isReliableCertificateSet() && archive.history.containsAll(archive.signers) &&
        archive.history.containsAll(installed.signers)
    ) {
        return UpdateSignatureComparison.MATCH
    }
    return UpdateSignatureComparison.MISMATCH
}

internal fun compareLegacyUpdateSignatures(installed: Set<String>, archive: Set<String>): UpdateSignatureComparison {
    if (!installed.isReliableCertificateSet() || !archive.isReliableCertificateSet()) {
        return UpdateSignatureComparison.UNAVAILABLE
    }
    return if (installed == archive) UpdateSignatureComparison.MATCH else UpdateSignatureComparison.MISMATCH
}

private fun Set<String>.isReliableCertificateSet(): Boolean = isNotEmpty() && none { it.isBlank() }

private fun UpdateSigningCertificates.hasReliableCurrentSigners(): Boolean =
    signers.isReliableCertificateSet() && hasMultipleSigners == (signers.size > 1)
