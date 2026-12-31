package com.example.sharedshopping

import android.app.Application
import android.os.SystemClock
import androidx.compose.foundation.lazy.items
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.net.HttpURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val STATE_SUBSCRIPTION_TIMEOUT_MS = 5000L
private const val HTTP_TOO_MANY_REQUESTS = 429
private const val RATE_LIMIT_COOLDOWN_MS = 60_000L

private fun pairFailure(error: Throwable): Int = when ((error as? SyncException)?.status) {
    HttpURLConnection.HTTP_FORBIDDEN -> R.string.pair_access_denied
    HttpURLConnection.HTTP_NOT_FOUND -> R.string.pair_invite_expired
    HttpURLConnection.HTTP_CONFLICT -> R.string.pair_household_exists
    HTTP_TOO_MANY_REQUESTS -> R.string.pair_rate_limited
    else -> R.string.pair_failed
}

internal enum class SyncState { LOCAL, WAITING, SYNCING, DONE, OFFLINE, AUTH, FAILED, CONFLICT, RATE_LIMITED }
internal class ShoppingModel(
    app: Application,
    private val repo: ShoppingRepository,
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime
) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, ShoppingRepository.open(app))
    val lists = repo.lists.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(STATE_SUBSCRIPTION_TIMEOUT_MS),
        emptyList()
    )
    val items = repo.items.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(STATE_SUBSCRIPTION_TIMEOUT_MS),
        emptyList()
    )
    val suggestions = repo.suggestions.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(STATE_SUBSCRIPTION_TIMEOUT_MS),
        emptyList()
    )
    val session = repo.session.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val pending = repo.pending.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STATE_SUBSCRIPTION_TIMEOUT_MS), 0)
    val syncState = MutableStateFlow(SyncState.LOCAL)
    val error = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    private var refreshing = false
    private var rateLimitUntilMs = 0L

    fun rateLimitRemainingMillis(): Long = (rateLimitUntilMs - elapsedRealtime()).coerceAtLeast(0L)

    private fun noteRateLimit() {
        rateLimitUntilMs = elapsedRealtime() + RATE_LIMIT_COOLDOWN_MS
        syncState.value = SyncState.RATE_LIMITED
    }
    init {
        operate { repo.seed(app.getString(R.string.default_list)) }
    }
    fun operate(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            if (e.status == HTTP_TOO_MANY_REQUESTS) noteRateLimit()
            error.emit(R.string.operation_failed)
        } catch (_: Throwable) {
            error.emit(R.string.operation_failed)
        }
    }
    fun addList(name: String, selected: (String) -> Unit) = operate { selected(repo.newList(name)) }
    fun rename(id: String, name: String) = operate { repo.renameList(id, name) }
    fun delete(id: String) = operate { repo.deleteList(id) }
    fun addItem(listId: String, name: String) = operate { repo.addItem(listId, name) }
    fun importItems(destination: ListRow, lines: List<ImportRow>, done: (Boolean) -> Unit) = operate {
        try {
            repo.importItems(destination.id, lines, expectedShared = destination.shared)
            done(true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            done(false)
        }
    }
    fun check(id: String, checked: Boolean) = operate { repo.patchItem(id, checked = checked) }
    fun edit(original: ItemRow, name: String, quantity: String, note: String) =
        operate { repo.editItem(original, name, quantity, note) }
    fun move(id: String, direction: Int) = operate { repo.move(id, direction) }
    fun remove(id: String, onDeleted: (ItemRow) -> Unit) = operate { repo.deleteItem(id)?.let(onDeleted) }
    fun undo(row: ItemRow) = operate { repo.restoreItem(row) }
    fun share(id: String) = operate {
        repo.shareList(id)
        syncState.value = SyncState.WAITING
        refresh()
    }
    private fun status(e: Throwable): SyncState = when {
        e is SyncException &&
            (
                e.status == HttpURLConnection.HTTP_UNAUTHORIZED ||
                    e.status == HttpURLConnection.HTTP_FORBIDDEN
                ) -> SyncState.AUTH

        e is SyncException && e.status == HTTP_TOO_MANY_REQUESTS -> SyncState.RATE_LIMITED

        e is IOException || (e is SyncException && e.status == HttpURLConnection.HTTP_UNAVAILABLE) -> SyncState.OFFLINE

        else -> SyncState.FAILED
    }
    fun pair(request: PairRequest, done: (Int?) -> Unit) = operate {
        try {
            repo.pair(request.endpoint, request.name, request.invite, request.enrollmentCode)
            syncState.value = SyncState.WAITING
            done(null)
            refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            syncState.value = status(e)
            done(pairFailure(e))
        }
    }
    fun invite(show: (String) -> Unit) = operate { show(repo.invite()) }
    fun devices(show: (List<DeviceMember>) -> Unit) = operate { show(repo.devices()) }
    fun revoke(id: String, done: () -> Unit) = operate {
        repo.revoke(id)
        done()
    }
    fun disconnect(remote: Boolean, done: () -> Unit) = operate {
        repo.disconnect(remote)
        syncState.value = SyncState.LOCAL
        done()
    }
    suspend fun refresh() {
        if (refreshing) return
        if (session.value == null) {
            syncState.value = SyncState.LOCAL
            return
        }
        if (syncState.value == SyncState.AUTH) return
        // Both the periodic poller and immediate/foreground/manual requests reach this guard.
        // Keep the monotonic deadline in the ViewModel, not in the lifecycle coroutine.
        if (rateLimitRemainingMillis() > 0) {
            syncState.value = SyncState.RATE_LIMITED
            return
        }
        refreshing = true
        if (syncState.value != SyncState.DONE || pending.value > 0) syncState.value = SyncState.SYNCING
        try {
            val r = repo.sync()
            syncState.value = if (r.ignored > 0) SyncState.CONFLICT else SyncState.DONE
            if (r.ignored > 0) error.emit(R.string.conflict_notice)
        } catch (e: CancellationException) {
            syncState.value = SyncState.WAITING
            throw e
        } catch (e: SyncException) {
            if (e.status == HTTP_TOO_MANY_REQUESTS) {
                noteRateLimit()
            } else {
                syncState.value = status(e)
            }
        } catch (e: Throwable) {
            syncState.value = status(e)
        } finally {
            refreshing = false
        }
    }
}
