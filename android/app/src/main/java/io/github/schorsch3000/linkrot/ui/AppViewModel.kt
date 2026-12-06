package io.github.schorsch3000.linkrot.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.schorsch3000.linkrot.api.Account
import io.github.schorsch3000.linkrot.api.ApiException
import io.github.schorsch3000.linkrot.api.Limits
import io.github.schorsch3000.linkrot.api.LinkrotApi
import io.github.schorsch3000.linkrot.api.Quota
import io.github.schorsch3000.linkrot.api.RemoteFile
import io.github.schorsch3000.linkrot.data.AccountStore
import io.github.schorsch3000.linkrot.upload.UploadWorker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/** The state of the app: the account, the files on the server and what can be done with them. */
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val store = AccountStore.get(application)
    val account: StateFlow<Account?> = store.account

    data class FilesState(
        val loading: Boolean = false,
        val files: List<RemoteFile> = emptyList(),
        val quota: Quota? = null,
        val error: String? = null,
        /** The token was revoked: connect again. */
        val unauthorized: Boolean = false,
        val loaded: Boolean = false,
    )

    private val _files = MutableStateFlow(FilesState())
    val files: StateFlow<FilesState> = _files.asStateFlow()

    private val _limits = MutableStateFlow<Limits?>(null)
    val limits: StateFlow<Limits?> = _limits.asStateFlow()

    /** Messages for a snackbar, one at a time. */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val uploads: Flow<List<WorkInfo>> by lazy { WorkManager.getInstance(application).getWorkInfosByTagFlow(UploadWorker.TAG) }

    private fun api(): LinkrotApi? = account.value?.let { LinkrotApi(it, userAgent = UploadWorker.USER_AGENT) }

    fun messageShown() {
        _message.value = null
    }

    fun refresh() {
        val api = api() ?: return
        _files.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                if (_limits.value == null) _limits.value = api.limits() ?: Limits.Unknown
                val list = api.files()
                _files.value = FilesState(files = list.files, quota = list.quota, loaded = true)
            } catch (e: ApiException) {
                _files.update { it.copy(loading = false, error = e.message, unauthorized = e.isUnauthorized) }
            } catch (e: IOException) {
                _files.update { it.copy(loading = false, error = "No connection to the server: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
    }

    /** Checks the account with the server (GET /limits) and keeps it if the token works. */
    suspend fun verify(candidate: Account): Limits {
        val api = LinkrotApi(candidate, userAgent = UploadWorker.USER_AGENT)
        return try {
            api.limits() ?: run {
                api.files() // a server from before /limits: the list proves the token
                Limits.Unknown
            }
        } catch (e: ApiException) {
            if (e.isUnauthorized) throw IOException("The server does not know this token.", e)
            throw e
        }
    }

    fun connect(candidate: Account, limits: Limits) {
        store.save(candidate)
        _limits.value = limits
        _files.value = FilesState()
        refresh()
    }

    fun disconnect() {
        store.clear()
        _limits.value = null
        _files.value = FilesState()
    }

    fun change(file: RemoteFile, lifetime: String?, uses: Int?, unlimited: Boolean) {
        val api = api() ?: return
        viewModelScope.launch {
            try {
                val updated = api.update(file.id, rmAfter = lifetime, uses = uses, unlimitedUses = unlimited)
                _files.update { state -> state.copy(files = state.files.map { if (it.id == updated.id) updated else it }) }
                _message.value = "Saved"
            } catch (e: IOException) {
                _message.value = e.message ?: "Not saved"
            }
        }
    }

    fun delete(file: RemoteFile) {
        val api = api() ?: return
        viewModelScope.launch {
            try {
                api.delete(file.id)
                _files.update { state -> state.copy(files = state.files.filterNot { it.id == file.id }) }
                _message.value = "${file.name} is gone"
            } catch (e: IOException) {
                _message.value = e.message ?: "Not deleted"
            }
        }
    }

    fun say(text: String) {
        _message.value = text
    }
}
