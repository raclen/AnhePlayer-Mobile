package com.dd3boh.outertune.viewmodels

import androidx.lifecycle.ViewModel
import com.dd3boh.outertune.backup.RestoreMode
import com.dd3boh.outertune.backup.SyncSummary
import com.dd3boh.outertune.backup.WebDavSyncManager
import com.dd3boh.outertune.backup.WebDavSyncStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val webDavSyncManager: WebDavSyncManager,
) : ViewModel() {
    val syncStatus: StateFlow<WebDavSyncStatus> = webDavSyncManager.status

    private val _hasPassword = MutableStateFlow(webDavSyncManager.readPassword().isNotEmpty())
    val hasPassword: StateFlow<Boolean> = _hasPassword.asStateFlow()

    fun readPassword(): String = webDavSyncManager.readPassword()

    fun savePassword(password: String) {
        webDavSyncManager.savePassword(password)
        _hasPassword.value = password.isNotEmpty()
    }

    suspend fun testConnection(url: String, username: String, password: String): Result<Unit> =
        webDavSyncManager.testConnection(url, username, password)

    suspend fun syncNow(): Result<SyncSummary> = webDavSyncManager.syncNow()

    suspend fun backupToWebDav(): Result<SyncSummary> = webDavSyncManager.backupToWebDav()

    suspend fun restoreFromWebDav(mode: RestoreMode): Result<SyncSummary> =
        webDavSyncManager.restoreFromWebDav(mode)
}
