package com.dd3boh.outertune.updates

import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Test

/** 仅测试签名策略，不依赖设备、网络或 UI。证书字符串只用于区分测试身份。 */
class UpdateSignatureVerifierTest {
    private val oldSigner = setOf("old")
    private val newSigner = setOf("new")
    private val multipleSigners = setOf("old", "second")

    @Suppress("DEPRECATION")
    @Test
    fun queryUsesBothFlagsFromAndroidPAndLegacyOnlyBeforeP() {
        val flags = PackageManager.GET_SIGNATURES or PackageManager.GET_SIGNING_CERTIFICATES
        for (sdkInt in listOf(28, 29, 33)) {
            assertEquals(flags, UpdateApkValidator.signatureQueryFlags(sdkInt))
        }
        assertEquals(PackageManager.GET_SIGNATURES, UpdateApkValidator.signatureQueryFlags(27))
    }

    @Test
    fun identicalCurrentSignerSetsMatchWithoutHistory() {
        assertEquals(UpdateSignatureComparison.MATCH, compareUpdateSignatures(single(oldSigner), single(oldSigner)))
        assertEquals(
            UpdateSignatureComparison.MATCH,
            compareUpdateSignatures(multiple(multipleSigners), multiple(setOf("second", "old"))),
        )
    }

    @Test
    fun singleSignerRotationRequiresTrustedForwardArchiveHistory() {
        assertEquals(
            UpdateSignatureComparison.MATCH,
            compareUpdateSignatures(single(oldSigner), single(newSigner, oldSigner + "middle" + newSigner)),
        )
        for (history in listOf(emptySet(), oldSigner, newSigner, newSigner + "unrelated", oldSigner + newSigner + "")) {
            assertEquals(
                UpdateSignatureComparison.MISMATCH,
                compareUpdateSignatures(single(oldSigner), single(newSigner, history)),
            )
        }
        // 已安装包的历史不能反向授权旧证书；只有新包的可信历史有效。
        assertEquals(
            UpdateSignatureComparison.MISMATCH,
            compareUpdateSignatures(single(newSigner, oldSigner + newSigner), single(oldSigner, oldSigner)),
        )
    }

    @Test
    fun multipleSignersRequireExactSetsEvenWithSharedHistory() {
        val installed = multiple(multipleSigners)
        val archives = listOf(
            single(oldSigner, multipleSigners),
            multiple(multipleSigners + "third", multipleSigners + "third"),
            multiple(setOf("old", "third"), multipleSigners + "third"),
        )
        for (archive in archives) {
            assertEquals(UpdateSignatureComparison.MISMATCH, compareUpdateSignatures(installed, archive))
        }
        assertEquals(
            UpdateSignatureComparison.MISMATCH,
            compareUpdateSignatures(single(oldSigner), multiple(multipleSigners)),
        )
    }

    @Test
    fun missingModernCurrentCertificatesAreUnavailableEvenWithEqualHistory() {
        val cases = listOf(
            null to null,
            single(oldSigner) to null,
            null to single(oldSigner),
            single(emptySet()) to single(oldSigner),
            single(oldSigner) to single(emptySet()),
            single(emptySet(), oldSigner) to single(emptySet(), oldSigner),
            single(oldSigner, oldSigner) to single(emptySet(), oldSigner),
            single(emptySet(), oldSigner) to single(newSigner, oldSigner + newSigner),
        )
        // 现代策略不接收 legacy 数据，任何旧证书集合都没有放行入口。
        for ((installed, archive) in cases) {
            assertEquals(UpdateSignatureComparison.UNAVAILABLE, compareUpdateSignatures(installed, archive))
        }
    }

    @Test
    fun malformedModernSignerDataIsUnavailable() {
        for (invalid in listOf(single(setOf("")), single(multipleSigners), multiple(oldSigner))) {
            assertEquals(UpdateSignatureComparison.UNAVAILABLE, compareUpdateSignatures(single(oldSigner), invalid))
            assertEquals(UpdateSignatureComparison.UNAVAILABLE, compareUpdateSignatures(invalid, single(oldSigner)))
        }
    }

    @Test
    fun legacyOnlyComparisonRequiresNonEmptyExactSignerSets() {
        assertEquals(UpdateSignatureComparison.MATCH, compareLegacyUpdateSignatures(oldSigner, oldSigner))
        assertEquals(
            UpdateSignatureComparison.MATCH,
            compareLegacyUpdateSignatures(multipleSigners, setOf("second", "old")),
        )
        assertEquals(UpdateSignatureComparison.MISMATCH, compareLegacyUpdateSignatures(oldSigner, newSigner))
        assertEquals(UpdateSignatureComparison.MISMATCH, compareLegacyUpdateSignatures(multipleSigners, oldSigner))
        for ((installed, archive) in listOf(
            emptySet<String>() to emptySet<String>(),
            oldSigner to emptySet(),
            emptySet<String>() to oldSigner,
            setOf("") to setOf(""),
        )) {
            assertEquals(UpdateSignatureComparison.UNAVAILABLE, compareLegacyUpdateSignatures(installed, archive))
        }
    }

    private fun single(signers: Set<String>, history: Set<String> = emptySet()) =
        UpdateSigningCertificates(signers = signers, history = history)

    private fun multiple(signers: Set<String>, history: Set<String> = emptySet()) =
        UpdateSigningCertificates(signers = signers, hasMultipleSigners = true, history = history)
}
