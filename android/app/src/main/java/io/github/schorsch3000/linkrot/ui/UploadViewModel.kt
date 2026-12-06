package io.github.schorsch3000.linkrot.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.schorsch3000.linkrot.api.Limits
import io.github.schorsch3000.linkrot.api.LinkrotApi
import io.github.schorsch3000.linkrot.data.AccountStore
import io.github.schorsch3000.linkrot.data.Choices
import io.github.schorsch3000.linkrot.model.Lifetime
import io.github.schorsch3000.linkrot.model.Lifetimes
import io.github.schorsch3000.linkrot.upload.Staging
import io.github.schorsch3000.linkrot.upload.UploadWorker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.UUID

/** The upload dialog: what was shared, the choices for it, and then the uploads it started. */
class UploadViewModel(application: Application) : AndroidViewModel(application) {
    private val choices = Choices(application)

    /** One thing to upload: a file (uri) or a shared text. */
    data class Item(val uri: Uri?, val text: String?, val name: String, val size: Long?)

    sealed interface Phase {
        data object Choosing : Phase
        data class Preparing(val index: Int, val count: Int, val copied: Long, val size: Long?) : Phase
        data class Running(val works: List<Pair<String, UUID>>) : Phase
        data class Failed(val message: String) : Phase
    }

    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items: StateFlow<List<Item>> = _items.asStateFlow()

    private val _phase = MutableStateFlow<Phase>(Phase.Choosing)
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    private val _limits = MutableStateFlow<Limits?>(null)
    val limits: StateFlow<Limits?> = _limits.asStateFlow()

    private val _lifetime = MutableStateFlow<Lifetime?>(null)
    val lifetime: StateFlow<Lifetime?> = _lifetime.asStateFlow()

    /** [UploadWorker.UNLIMITED] or a number of downloads. */
    private val _uses = MutableStateFlow(UploadWorker.UNLIMITED)
    val uses: StateFlow<Int> = _uses.asStateFlow()

    private var started = false

    /** Takes what was shared, once (a rotation does not take it again). */
    fun offer(items: List<Item>) {
        if (started) return
        started = true
        _items.value = items
        loadLimits()
    }

    private fun loadLimits() {
        val account = AccountStore.get(getApplication()).account.value ?: return
        viewModelScope.launch {
            val limits = try {
                LinkrotApi(account, userAgent = UploadWorker.USER_AGENT).limits() ?: Limits.Unknown
            } catch (_: IOException) {
                Limits.Unknown // offline: the upload waits for the network anyway, the server checks the choice
            }
            _limits.value = limits
            val remembered = choices.lifetime?.let { value -> Lifetimes.choices(limits).firstOrNull { it.value == value } }
            _lifetime.value = remembered ?: Lifetimes.default(limits)
            _uses.value = choices.uses ?: limits.uses.default ?: UploadWorker.UNLIMITED
        }
    }

    fun rename(index: Int, name: String) {
        _items.update { list -> list.mapIndexed { i, item -> if (i == index) item.copy(name = name) else item } }
    }

    fun pickLifetime(lifetime: Lifetime) {
        _lifetime.value = lifetime
    }

    fun pickUses(uses: Int) {
        _uses.value = uses
    }

    /** Copies every item into the cache (while the permission to read it lasts) and queues its upload. */
    fun start() {
        val app = getApplication<Application>()
        val list = _items.value.map { it.copy(name = it.name.trim().ifEmpty { "file" }) }
        val lifetime = _lifetime.value
        val uses = _uses.value
        choices.lifetime = lifetime?.value
        choices.uses = uses
        viewModelScope.launch {
            val works = mutableListOf<Pair<String, UUID>>()
            try {
                list.forEachIndexed { index, item ->
                    _phase.value = Phase.Preparing(index, list.size, 0, item.size)
                    val staged = if (item.text != null) {
                        Staging.stageText(app, item.text, item.name)
                    } else {
                        Staging.stage(app, item.uri!!, item.name) { copied -> _phase.value = Phase.Preparing(index, list.size, copied, item.size) }
                    }
                    works += item.name to UploadWorker.enqueue(app, staged, item.name, lifetime?.value, uses)
                }
                _phase.value = Phase.Running(works)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _phase.value = if (works.isEmpty()) Phase.Failed("Cannot read the file: ${e.message ?: e.javaClass.simpleName}") else Phase.Running(works)
            }
        }
    }

    /** The state of the uploads that were started, in their order. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val works: Flow<List<Pair<String, WorkInfo?>>> = phase.flatMapLatest { phase ->
        if (phase !is Phase.Running) return@flatMapLatest flowOf(emptyList())
        val manager = WorkManager.getInstance(getApplication())
        val flows = phase.works.map { (name, id) -> manager.getWorkInfoByIdFlow(id).let { flow -> combine(flow, flowOf(name)) { info, n -> n to info } } }
        combine(flows) { it.toList() }
    }
}
