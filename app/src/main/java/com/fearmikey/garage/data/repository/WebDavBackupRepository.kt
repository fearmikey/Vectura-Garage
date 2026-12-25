package com.fearmikey.garage.data.repository

import android.content.Context
import com.fearmikey.garage.R
import com.fearmikey.garage.data.local.CloudBackupPreferencesManager
import com.fearmikey.garage.data.localnet.LocalNetworkAccess
import com.fearmikey.garage.data.sync.GarageSyncPreferences
import com.fearmikey.garage.data.sync.WebDavSyncOverlap
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private val ZIP_MEDIA_TYPE = "application/zip".toMediaType()
private const val BACKUP_FILE_NAME = "garage-backup.zip"

/**
 * Uploads the app's backup zip to a user-supplied WebDAV server (e.g.
 * Nextcloud, ownCloud) using raw HTTP requests -- WebDAV isn't a REST API so
 * this deliberately doesn't go through Retrofit.
 */
@Singleton
open class WebDavBackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backupRepository: BackupRepository,
    private val cloudBackupPreferencesManager: CloudBackupPreferencesManager,
    baseClient: OkHttpClient,
    /** Null only in tests that don't care about Garage Server sync. */
    private val garageSyncPreferences: GarageSyncPreferences? = null,
) {

    // Backup zips can be large, so allow longer reads/writes than the shared default.
    private val client = baseClient.newBuilder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    /** WebDAV backups pause while Garage Server sync is on for the same server ([WebDavSyncOverlap]). */
    open suspend fun pausedForGarageSync(): Boolean {
        val sync = garageSyncPreferences?.current() ?: return false
        return WebDavSyncOverlap.paused(sync, cloudBackupPreferencesManager.webdavUrl.first())
    }

    open suspend fun syncNow(): BackupResult = withContext(Dispatchers.IO) {
        if (pausedForGarageSync()) {
            return@withContext BackupResult.Failure(context.getString(R.string.webdav_paused_for_sync_short), retryable = false)
        }
        val enabled = cloudBackupPreferencesManager.cloudSyncEnabled.first()
        val url = cloudBackupPreferencesManager.webdavUrl.first()
        val username = cloudBackupPreferencesManager.webdavUsername.first()
        val password = cloudBackupPreferencesManager.getWebdavPassword().orEmpty()

        if (!enabled || url.isBlank() || username.isBlank()) {
            return@withContext BackupResult.Failure(context.getString(R.string.webdav_error_not_configured), retryable = false)
        }
        // Android 17: a local server is unreachable without the local network permission. Say so
        // before exporting a whole backup that would only time out.
        localNetworkBlocked(url)?.let { blocked ->
            cloudBackupPreferencesManager.setLastSyncError(blocked.message)
            return@withContext blocked
        }

        val tempFile = File(context.cacheDir, "cloud_backup_upload.zip")
        try {
            when (val exportResult = backupRepository.exportBackupToFile(tempFile)) {
                is BackupResult.Failure -> {
                    cloudBackupPreferencesManager.setLastSyncError(exportResult.message)
                    return@withContext exportResult
                }
                BackupResult.Success -> Unit
            }

            val requestUrl = buildBackupUrl(url)
            val request = Request.Builder()
                .url(requestUrl)
                .header("Authorization", Credentials.basic(username, password))
                .put(tempFile.asRequestBody(ZIP_MEDIA_TYPE))
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    cloudBackupPreferencesManager.setLastSyncTimestamp(System.currentTimeMillis())
                    cloudBackupPreferencesManager.setLastSyncError(null)
                    BackupResult.Success
                } else {
                    val message = context.getString(
                        R.string.webdav_error_upload_http,
                        "${response.code} ${response.message}".trim(),
                    )
                    cloudBackupPreferencesManager.setLastSyncError(message)
                    // Rejected credentials won't fix themselves; server errors / timeouts might.
                    val retryable = (response.code != 401) && (response.code != 403)
                    BackupResult.Failure(message, retryable = retryable)
                }
            }
        } catch (e: Exception) {
            val base = e.message ?: context.getString(R.string.webdav_error_sync_unknown)
            val local = LocalNetworkAccess.describeFailure(context, url, e, base)
            val message = local?.message ?: base
            cloudBackupPreferencesManager.setLastSyncError(message)
            if (local?.blocked == true) {
                BackupResult.Failure(message, retryable = false, localNetworkHost = local.host)
            } else {
                BackupResult.Failure(message)
            }
        } finally {
            tempFile.delete()
        }
    }

    /**
     * Lightweight reachability + credential check used by the "Test
     * connection" button. Doesn't touch stored preferences so it can be used
     * to validate values before they're saved.
     */
    suspend fun testConnection(url: String, username: String, password: String): BackupResult =
        withContext(Dispatchers.IO) {
            if (url.isBlank() || username.isBlank()) {
                return@withContext BackupResult.Failure(context.getString(R.string.webdav_error_url_username_required))
            }
            localNetworkBlocked(url)?.let { return@withContext it }
            try {
                val request = Request.Builder()
                    .url(normalizeBaseUrl(url))
                    .header("Authorization", Credentials.basic(username, password))
                    .method("PROPFIND", null)
                    .header("Depth", "0")
                    .build()

                client.newCall(request).execute().use { response ->
                    // WebDAV servers reply 207 Multi-Status to PROPFIND; a
                    // plain 2xx is also accepted in case the endpoint doesn't
                    // implement PROPFIND but is otherwise reachable.
                    if (response.isSuccessful || response.code == 207) {
                        BackupResult.Success
                    } else if (response.code == 401 || response.code == 403) {
                        BackupResult.Failure(context.getString(R.string.webdav_error_auth))
                    } else {
                        // The caller already prefixes this with "Connection failed:" (msg_connection_failed).
                        BackupResult.Failure("HTTP ${response.code} ${response.message}".trim())
                    }
                }
            } catch (e: Exception) {
                val base = e.message ?: context.getString(R.string.webdav_error_test_unknown)
                val local = LocalNetworkAccess.describeFailure(context, url, e, base)
                BackupResult.Failure(local?.message ?: base, localNetworkHost = if (local?.blocked == true) local.host else null)
            }
        }

    /** Android 17 blocks local servers while the local network permission is missing. */
    private suspend fun localNetworkBlocked(url: String): BackupResult.Failure? {
        val host = LocalNetworkAccess.blockedHost(context, url) ?: return null
        return BackupResult.Failure(LocalNetworkAccess.blockedMessage(context, host), retryable = false, localNetworkHost = host)
    }

    private fun buildBackupUrl(url: String): String = normalizeBaseUrl(url) + BACKUP_FILE_NAME

    private fun normalizeBaseUrl(url: String): String {
        val trimmed = url.trim()
        return if (trimmed.endsWith("/")) trimmed else "$trimmed/"
    }
}
