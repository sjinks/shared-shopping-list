package com.example.sharedshopping

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var incoming by mutableStateOf<String?>(null)
    private fun receive(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            incoming = runCatching { intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().take(20_001) }.getOrDefault("")
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) receive(intent)
        setContent {
            val model: ShoppingModel = viewModel()
            MaterialTheme(colorScheme = shoppingColors(isSystemInDarkTheme())) {
                ShoppingScreen(model, incoming) {
                    incoming =
                        null
                }
            }
            LaunchedEffect(model) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    while (true) {
                        model.refresh()
                        delay(
                            if (model.syncState.value == SyncState.OFFLINE ||
                                model.syncState.value == SyncState.FAILED
                            ) {
                                30_000
                            } else {
                                8_000
                            }
                        )
                    }
                }
            }
        }
    }
}
internal fun shoppingColors(dark: Boolean): ColorScheme = if (dark) {
    darkColorScheme(
        primary = Color(
            0xFFA7D9AF
        ),
        onPrimary = Color(0xFF12391F), primaryContainer = Color(0xFF245033), onPrimaryContainer = Color(0xFFD6F7DB),
        background = Color(
            0xFF101913
        ),
        onBackground = Color(0xFFE9F0E9), surface = Color(0xFF17221A), onSurface = Color(0xFFE9F0E9),
        surfaceVariant = Color(0xFF28362C), onSurfaceVariant = Color(0xFFD0DDD2), outline = Color(0xFF9BAFA0)
    )
} else {
    lightColorScheme(
        primary = Color(
            0xFF166534
        ),
        onPrimary = Color.White, primaryContainer = Color(0xFFCDEED2), onPrimaryContainer = Color(0xFF12391F),
        background = Color(
            0xFFF6F9F5
        ),
        onBackground = Color(0xFF18251A), surface = Color.White, onSurface = Color(0xFF18251A),
        surfaceVariant = Color(0xFFE7EFE7), onSurfaceVariant = Color(0xFF425348), outline = Color(0xFF63776A)
    )
}

internal enum class SyncState { LOCAL, WAITING, SYNCING, DONE, OFFLINE, AUTH, FAILED, CONFLICT }
internal class ShoppingModel(app: Application, private val repo: ShoppingRepository) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, ShoppingRepository.open(app))
    val lists = repo.lists.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val items = repo.items.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val suggestions = repo.suggestions.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val session = repo.session.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val pending = repo.pending.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val syncState = MutableStateFlow(SyncState.LOCAL)
    val error = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    private var refreshing = false
    init {
        operate { repo.seed(app.getString(R.string.default_list)) }
    }
    fun operate(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (
            e: CancellationException
        ) {
            throw e
        } catch (_: Throwable) {
            error.emit(R.string.operation_failed)
        }
    }
    fun addList(name: String, selected: (String) -> Unit) = operate { selected(repo.newList(name)) }
    fun rename(id: String, name: String) = operate { repo.renameList(id, name) }
    fun delete(id: String) = operate { repo.deleteList(id) }
    fun addItem(listId: String, name: String) = operate { repo.addItem(listId, name) }
    fun importItems(listId: String, lines: List<ImportRow>, done: (Boolean) -> Unit) = operate {
        try {
            repo.importItems(listId, lines)
            done(true)
        } catch (
            e: CancellationException
        ) {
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
        e is SyncException && (e.status == 401 || e.status == 403) -> SyncState.AUTH
        e is IOException || (e is SyncException && e.status == 503) -> SyncState.OFFLINE
        else -> SyncState.FAILED
    }
    fun pair(endpoint: String, name: String, invite: String?, done: (Boolean) -> Unit) = operate {
        try {
            repo.pair(endpoint, name, invite)
            syncState.value = SyncState.WAITING
            done(true)
            refresh()
        } catch (
            e: CancellationException
        ) {
            throw e
        } catch (e: Throwable) {
            syncState.value = status(e)
            done(false)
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
        refreshing = true
        if (syncState.value != SyncState.DONE || pending.value > 0) syncState.value = SyncState.SYNCING
        try {
            val r = repo.sync()
            syncState.value = if (r.ignored > 0) SyncState.CONFLICT else SyncState.DONE
            if (r.ignored > 0) error.emit(R.string.conflict_notice)
        } catch (
            e: CancellationException
        ) {
            syncState.value = SyncState.WAITING
            throw e
        } catch (
            e: Throwable
        ) {
            syncState.value = status(e)
        } finally {
            refreshing = false
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShoppingScreen(model: ShoppingModel, incoming: String? = null, clearIncoming: () -> Unit = {}) {
    val lists by model.lists.collectAsStateWithLifecycle()
    val allItems by model.items.collectAsStateWithLifecycle()
    val suggestions by model.suggestions.collectAsStateWithLifecycle()
    val session by model.session.collectAsStateWithLifecycle()
    val pending by model.pending.collectAsStateWithLifecycle()
    val syncState by model.syncState.collectAsStateWithLifecycle()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = lists.firstOrNull { it.id == selectedId } ?: lists.firstOrNull()
    val listItems = allItems.filter { it.listId == selected?.id }
    val unchecked = listItems.filterNot { it.checked }
    val checked = listItems.filter { it.checked }
    val nativeSuggestions = stringArrayResource(R.array.common_grocery_items)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val undoText = stringResource(R.string.undo)
    val removedText = stringResource(R.string.item_removed)
    var input by rememberSaveable(selected?.id) { mutableStateOf("") }
    var listMenu by remember { mutableStateOf(false) }
    var actionsMenu by remember { mutableStateOf(false) }
    var listDialog by remember { mutableStateOf<String?>(null) }
    var pasteImport by remember { mutableStateOf(false) }
    var editItem by remember { mutableStateOf<ItemRow?>(null) }
    var pairDialog by remember { mutableStateOf(false) }
    var shareConfirm by remember { mutableStateOf(false) }
    var deleteConfirm by remember { mutableStateOf(false) }
    var disconnectConfirm by remember { mutableStateOf<Boolean?>(null) }
    var inviteCode by remember { mutableStateOf<String?>(null) }
    var devices by remember { mutableStateOf<List<DeviceMember>?>(null) }
    var revokeDevice by remember { mutableStateOf<DeviceMember?>(null) }
    LaunchedEffect(model) { model.error.collect { snackbar.showSnackbar(context.getString(it)) } }
    fun add(text: String) {
        val id = selected?.id ?: return
        if (validName(text)) {
            model.addItem(id, text)
            input = ""
        }
    }
    fun shareText() {
        val l = selected ?: return
        val body = formatSharedText(l.name, listItems)
        context.startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body),
                context.getString(R.string.send_text_copy)
            )
        )
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Column(
                Modifier.fillMaxWidth().zIndex(
                    1f
                ).background(MaterialTheme.colorScheme.background).padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                // The title itself is a list picker; the chevron and overflow are
                // familiar navigation affordances, not oversized primary buttons.
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        ListTitle(
                            name = selected?.name ?: stringResource(R.string.no_lists),
                            description = stringResource(
                                R.string.switch_list,
                                selected?.name ?: stringResource(R.string.no_lists)
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("list-selector")
                        ) { listMenu = true }
                        DropdownMenu(expanded = listMenu, onDismissRequest = { listMenu = false }) {
                            lists.forEach { l ->
                                DropdownMenuItem(text = {
                                    Text(
                                        stringResource(
                                            if (l.shared) R.string.shared_list_option else R.string.local_list_option,
                                            l.name
                                        )
                                    )
                                }, onClick = {
                                    selectedId =
                                        l.id
                                    listMenu = false
                                })
                            }
                            DropdownMenuItem(text = { Text(stringResource(R.string.new_list)) }, onClick = {
                                listDialog = "new"
                                listMenu =
                                    false
                            })
                        }
                    }
                    if (selected != null) {
                        Box {
                            IconControl(
                                ControlGlyph.OVERFLOW,
                                stringResource(R.string.list_actions),
                                Modifier.testTag("list-actions")
                            ) { actionsMenu = true }
                            DropdownMenu(expanded = actionsMenu, onDismissRequest = { actionsMenu = false }) {
                                fun close() {
                                    actionsMenu = false
                                }
                                DropdownMenuItem(text = { Text(stringResource(R.string.new_list)) }, onClick = {
                                    close()
                                    listDialog =
                                        "new"
                                })
                                DropdownMenuItem(text = { Text(stringResource(R.string.rename_list)) }, onClick = {
                                    close()
                                    listDialog =
                                        "rename"
                                })
                                DropdownMenuItem(text = { Text(stringResource(R.string.send_text_copy)) }, onClick = {
                                    close()
                                    shareText()
                                })
                                DropdownMenuItem(text = { Text(stringResource(R.string.import_from_text)) }, onClick = {
                                    close()
                                    pasteImport =
                                        true
                                })
                                if (BuildConfig.DEBUG) {
                                    if (session ==
                                        null
                                    ) {
                                        DropdownMenuItem(text = {
                                            Text(stringResource(R.string.share_live))
                                        }, onClick = {
                                            close()
                                            pairDialog =
                                                true
                                        })
                                    } else {
                                        if (!selected.shared) {
                                            DropdownMenuItem(text = {
                                                Text(stringResource(R.string.share_live))
                                            }, onClick = {
                                                close()
                                                shareConfirm =
                                                    true
                                            })
                                        }
                                        if (session?.role == "owner") {
                                            DropdownMenuItem(text = {
                                                Text(stringResource(R.string.invite_partner))
                                            }, onClick = {
                                                close()
                                                model.invite {
                                                    inviteCode =
                                                        it
                                                }
                                            })
                                            DropdownMenuItem(text = {
                                                Text(stringResource(R.string.manage_devices))
                                            }, onClick = {
                                                close()
                                                model.devices {
                                                    devices =
                                                        it
                                                }
                                            })
                                        }
                                        DropdownMenuItem(text = { Text(stringResource(R.string.sync_now)) }, onClick = {
                                            close()
                                            scope.launch { model.refresh() }
                                        })
                                        DropdownMenuItem(text = {
                                            Text(
                                                stringResource(
                                                    if (session?.role ==
                                                        "owner"
                                                    ) {
                                                        R.string.delete_household
                                                    } else {
                                                        R.string.leave_household
                                                    }
                                                )
                                            )
                                        }, onClick = {
                                            close()
                                            disconnectConfirm =
                                                true
                                        })
                                        DropdownMenuItem(text = {
                                            Text(stringResource(R.string.forget_pairing))
                                        }, onClick = {
                                            close()
                                            disconnectConfirm =
                                                false
                                        })
                                    }
                                }
                                DropdownMenuItem(text = { Text(stringResource(R.string.delete_list)) }, onClick = {
                                    close()
                                    deleteConfirm =
                                        true
                                })
                            }
                        }
                    }
                }
                if (selected != null) {
                    if (listItems.isNotEmpty()) {
                        Text(
                            stringResource(R.string.progress, checked.size, listItems.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(
                                start = 4.dp,
                                bottom = 6.dp
                            ).testTag("list-progress").semantics {
                                liveRegion =
                                    LiveRegionMode.Polite
                            }
                        )
                    }
                    if (selected.shared) {
                        Text(
                            when {
                                syncState == SyncState.AUTH -> stringResource(R.string.sync_auth)
                                syncState == SyncState.OFFLINE -> stringResource(R.string.sync_offline, pending)
                                syncState == SyncState.FAILED -> stringResource(R.string.sync_failed, pending)
                                pending > 0 -> stringResource(R.string.sync_pending, pending)
                                syncState == SyncState.SYNCING -> stringResource(R.string.syncing)
                                syncState == SyncState.DONE -> stringResource(R.string.sync_done)
                                syncState == SyncState.CONFLICT -> stringResource(R.string.sync_conflict)
                                else -> stringResource(R.string.sync_waiting)
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp).semantics {
                                liveRegion =
                                    LiveRegionMode.Polite
                            }
                        )
                    }
                }
            }
            HorizontalDivider()
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f).clipToBounds().testTag("checklist"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            ) {
                if (selected == null) {
                    item {
                        Column(
                            Modifier.fillParentMaxHeight().fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            EmptyChecklistGlyph()
                            Spacer(Modifier.height(16.dp))
                            Text(
                                stringResource(R.string.no_lists),
                                style = MaterialTheme.typography.titleLarge,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(Modifier.height(12.dp))
                            ActionSurface(stringResource(R.string.new_list), accent = true) { listDialog = "new" }
                        }
                    }
                } else if (listItems.isEmpty()) {
                    item {
                        Column(
                            Modifier.fillParentMaxHeight().fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            EmptyChecklistGlyph()
                            Spacer(Modifier.height(16.dp))
                            Text(
                                stringResource(R.string.empty_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                stringResource(R.string.empty_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
                items(unchecked, key = { it.id }) { row ->
                    GroceryRow(
                        row,
                        canUp = unchecked.firstOrNull()?.id != row.id,
                        canDown = unchecked.lastOrNull()?.id != row.id,
                        onToggle = {
                            model.check(row.id, it)
                        },
                        onEdit = { editItem = row },
                        onMove = { model.move(row.id, it) },
                        onDelete = {
                            model.remove(row.id) { deleted ->
                                scope.launch {
                                    snackbar.currentSnackbarData?.dismiss()
                                    if (snackbar.showSnackbar(removedText, undoText) ==
                                        SnackbarResult.ActionPerformed
                                    ) {
                                        model.undo(deleted)
                                    }
                                }
                            }
                        }
                    )
                }
                if (checked.isNotEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.completed),
                            Modifier.padding(top = 16.dp, bottom = 4.dp).semantics {
                                heading()
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                items(checked, key = { it.id }) { row ->
                    GroceryRow(
                        row,
                        canUp = checked.firstOrNull()?.id != row.id,
                        canDown = checked.lastOrNull()?.id != row.id,
                        onToggle = {
                            model.check(row.id, it)
                        },
                        onEdit = { editItem = row },
                        onMove = { model.move(row.id, it) },
                        onDelete = {
                            model.remove(row.id) { deleted ->
                                scope.launch {
                                    snackbar.currentSnackbarData?.dismiss()
                                    if (snackbar.showSnackbar(removedText, undoText) ==
                                        SnackbarResult.ActionPerformed
                                    ) {
                                        model.undo(deleted)
                                    }
                                }
                            }
                        }
                    )
                }
            }
            SnackbarHost(snackbar, Modifier.padding(horizontal = 8.dp))
            if (selected != null) {
                Surface(modifier = Modifier.zIndex(1f), color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.fillMaxWidth()) {
                        HorizontalDivider()
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            val large = LocalDensity.current.fontScale > 1.3f
                            val matches = if (input.isBlank()) {
                                emptyList()
                            } else {
                                (
                                    suggestions.map {
                                        it.name
                                    } + nativeSuggestions
                                    ).distinctBy { it.lowercase(java.util.Locale.ROOT) }.filter {
                                    it.startsWith(input.trim(), true) &&
                                        !it.equals(input.trim(), true)
                                }.take(if (large) 1 else 3)
                            }
                            if (matches.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(bottom = 4.dp)
                                ) {
                                    matches.forEach { name ->
                                        ActionSurface(
                                            name,
                                            description = stringResource(R.string.add_suggestion, name)
                                        ) {
                                            add(name)
                                        }
                                    }
                                }
                            }
                            if (large) {
                                EntryField(input, { input = it }, { add(input) }, Modifier.fillMaxWidth())
                                Spacer(Modifier.height(8.dp))
                                AddControl(Modifier.fillMaxWidth().testTag("add-item"), validName(input)) { add(input) }
                                // Align to the visual border below the floating label.
                            } else {
                                Row(
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    EntryField(input, { input = it }, { add(input) }, Modifier.weight(1f))
                                    AddControl(Modifier.testTag("add-item"), validName(input)) { add(input) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if ((incoming != null || pasteImport) && selected != null) {
        val fromShare = incoming != null
        val dismiss = {
            pasteImport = false
            clearIncoming()
        }
        TextImportDialog(selected.name, initial = incoming.orEmpty(), fromShare = fromShare, onDismiss = dismiss) {
                rows,
                finished
            ->
            model.importItems(selected.id, rows) { success ->
                finished(success)
                if (success) dismiss()
            }
        }
    }
    listDialog?.let { mode ->
        NameDialog(
            title = stringResource(
                if (mode ==
                    "new"
                ) {
                    R.string.new_list
                } else {
                    R.string.rename_list
                }
            ),
            initial = if (mode ==
                "new"
            ) {
                ""
            } else {
                selected?.name.orEmpty()
            },
            onDismiss = { listDialog = null }
        ) { name ->
            if (mode == "new") model.addList(name) { selectedId = it } else selected?.let { model.rename(it.id, name) }
            listDialog = null
        }
    }
    editItem?.let { item ->
        ItemEditDialog(item, onDismiss = { editItem = null }) { name, qty, note ->
            model.edit(item, name, qty, note)
            editItem =
                null
        }
    }
    if (pairDialog) {
        PairDialog(onDismiss = { pairDialog = false }) { endpoint, name, invite, complete ->
            model.pair(endpoint, name, invite) { ok ->
                complete(ok)
                if (ok) {
                    pairDialog =
                        false
                }
            }
        }
    }
    if (shareConfirm &&
        selected != null
    ) {
        ConfirmDialog(
            stringResource(
                R.string.share_live
            ),
            stringResource(R.string.share_confirm, selected.name),
            stringResource(R.string.share_live),
            {
                shareConfirm =
                    false
            }
        ) {
            model.share(selected.id)
            shareConfirm = false
        }
    }
    if (deleteConfirm &&
        selected != null
    ) {
        ConfirmDialog(
            stringResource(
                R.string.delete_list
            ),
            stringResource(R.string.delete_list_confirm, selected.name),
            stringResource(R.string.delete),
            {
                deleteConfirm =
                    false
            }
        ) {
            model.delete(selected.id)
            selectedId = null
            deleteConfirm = false
        }
    }
    disconnectConfirm?.let { remote ->
        ConfirmDialog(
            stringResource(
                if (!remote) {
                    R.string.forget_pairing
                } else if (session?.role ==
                    "owner"
                ) {
                    R.string.delete_household
                } else {
                    R.string.leave_household
                }
            ),
            stringResource(
                if (!remote) {
                    R.string.forget_confirm
                } else if (session?.role ==
                    "owner"
                ) {
                    R.string.delete_household_confirm
                } else {
                    R.string.leave_household_confirm
                }
            ),
            stringResource(R.string.confirm),
            {
                disconnectConfirm = null
            }
        ) { model.disconnect(remote) { disconnectConfirm = null } }
    }
    inviteCode?.let { code ->
        AlertDialog(
            onDismissRequest = { inviteCode = null },
            title = { Text(stringResource(R.string.invite_partner)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.invite_explained))
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(code, Modifier.padding(top = 12.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    context.startActivity(
                        Intent.createChooser(
                            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, code),
                            context.getString(R.string.invite_partner)
                        )
                    )
                    inviteCode = null
                }) { Text(stringResource(R.string.send_invite)) }
            },
            dismissButton = { TextButton(onClick = { inviteCode = null }) { Text(stringResource(R.string.close)) } }
        )
    }
    devices?.let { members ->
        AlertDialog(
            onDismissRequest = { devices = null },
            title = { Text(stringResource(R.string.manage_devices)) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    members.forEach { m ->
                        Text(m.name, style = MaterialTheme.typography.titleMedium)
                        if (m.role ==
                            "member"
                        ) {
                            ActionSurface(stringResource(R.string.revoke_device)) { revokeDevice = m }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { devices = null }) { Text(stringResource(R.string.close)) } }
        )
    }
    revokeDevice?.let { m ->
        ConfirmDialog(
            stringResource(
                R.string.revoke_device
            ),
            stringResource(R.string.revoke_confirm, m.name),
            stringResource(R.string.confirm),
            {
                revokeDevice =
                    null
            }
        ) {
            model.revoke(m.id) {
                revokeDevice = null
                model.devices { devices = it }
            }
        }
    }
}

@Composable private fun EntryField(value: String, onChange: (String) -> Unit, onAdd: () -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value,
        onValueChange = {
            if (it.length <= 120) onChange(it)
        },
        modifier = modifier.testTag("quick-add"),
        label = {
            Text(stringResource(R.string.quick_add_label))
        },
        placeholder = { Text(stringResource(R.string.quick_add_placeholder)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = {
            onAdd()
        })
    )
}

/** Vector controls keep actual clickable bounds at 48dp regardless of text or font scale. */
private enum class ControlGlyph { CHEVRON, OVERFLOW }

@Composable private fun Glyph(glyph: ControlGlyph, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        when (glyph) {
            ControlGlyph.CHEVRON -> {
                drawLine(
                    color,
                    Offset(w * .28f, h * .40f),
                    Offset(w * .50f, h * .62f),
                    strokeWidth = w * .085f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color,
                    Offset(w * .50f, h * .62f),
                    Offset(w * .72f, h * .40f),
                    strokeWidth = w * .085f,
                    cap = StrokeCap.Round
                )
            }

            ControlGlyph.OVERFLOW -> for (y in listOf(.26f, .50f, .74f)) {
                drawCircle(color, radius = w * .085f, center = Offset(w * .50f, h * y))
            }
        }
    }
}

@Composable private fun ListTitle(name: String, description: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).semantics {
            contentDescription = description
            role =
                Role.Button
        },
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                name,
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(6.dp))
            Glyph(ControlGlyph.CHEVRON, MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun IconControl(glyph: ControlGlyph, description: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(48.dp).semantics {
            contentDescription = description
            role = Role.Button
        },
        shape = CircleShape,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Glyph(glyph, MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun AddControl(modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    // Keep a word label rather than an ambiguous '+' for a first-time shopper.
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 56.dp).semantics {
            role = Role.Button
        },
        color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (enabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        shape = MaterialTheme.shapes.medium
    ) {
        Box(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                stringResource(R.string.add_item),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable private fun EmptyChecklistGlyph() {
    val ink = MaterialTheme.colorScheme.primary
    Box(
        Modifier.size(68.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(40.dp)) {
            val w = size.width
            val h = size.height
            val line = w * .045f
            drawRoundRect(
                ink,
                topLeft = Offset(w * .16f, h * .10f),
                size = Size(w * .68f, h * .80f),
                cornerRadius = CornerRadius(w * .08f),
                style = Stroke(line)
            )
            for (y in listOf(.33f, .55f, .74f)) {
                drawLine(
                    ink,
                    Offset(w * .28f, h * (y - .02f)),
                    Offset(w * .33f, h * (y + .03f)),
                    line,
                    cap = StrokeCap.Round
                )
                drawLine(
                    ink,
                    Offset(w * .33f, h * (y + .03f)),
                    Offset(w * .41f, h * (y - .06f)),
                    line,
                    cap = StrokeCap.Round
                )
                drawLine(ink, Offset(w * .50f, h * y), Offset(w * .70f, h * y), line, cap = StrokeCap.Round)
            }
        }
    }
}

@Composable private fun ActionSurface(
    text: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    accent: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val semantics = if (description == null) Modifier else Modifier.semantics { contentDescription = description }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp).then(semantics),
        color = if (accent && enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        contentColor = if (accent &&
            enabled
        ) {
            MaterialTheme.colorScheme.onPrimary
        } else if (enabled) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        border = if (accent && enabled) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = MaterialTheme.shapes.medium
    ) {
        Box(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = if (description !=
                    null
                ) {
                    3
                } else {
                    Int.MAX_VALUE
                },
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable private fun GroceryRow(
    row: ItemRow,
    canUp: Boolean,
    canDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onMove: (Int) -> Unit,
    onDelete: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(
                1f
            ).heightIn(
                min = 52.dp
            ).toggleable(value = row.checked, role = Role.Checkbox, onValueChange = onToggle).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(row.checked, onCheckedChange = null, modifier = Modifier.padding(end = 8.dp))
            Column(Modifier.weight(1f).padding(end = 4.dp)) {
                Text(
                    row.name,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (row.checked) TextDecoration.LineThrough else TextDecoration.None,
                    color = if (row.checked) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                val secondary = listOf(row.quantity, row.note).filter { it.isNotBlank() }.joinToString(" · ")
                if (secondary.isNotBlank()) {
                    Text(
                        secondary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Box {
            IconControl(
                ControlGlyph.OVERFLOW,
                stringResource(R.string.item_actions, row.name),
                Modifier.testTag("item-actions-" + row.id)
            ) {
                menu = true
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.edit_item)) }, onClick = {
                    menu = false
                    onEdit()
                })
                DropdownMenuItem(text = { Text(stringResource(R.string.move_up)) }, enabled = canUp, onClick = {
                    menu = false
                    onMove(-1)
                })
                DropdownMenuItem(text = { Text(stringResource(R.string.move_down)) }, enabled = canDown, onClick = {
                    menu = false
                    onMove(1)
                })
                DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = {
                    menu = false
                    onDelete()
                })
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = .22f))
}

@Composable private fun TextImportDialog(
    listName: String,
    initial: String,
    fromShare: Boolean,
    onDismiss: () -> Unit,
    onImport: (List<ImportRow>, (Boolean) -> Unit) -> Unit
) {
    // Paste text is a transient value, not saved to Android's instance-state bundle.
    var raw by remember(initial) { mutableStateOf(initial) }
    var preview by remember(initial, fromShare) { mutableStateOf(fromShare) }
    var heading by remember(initial) { mutableStateOf(explicitExportHeader(initial)) }
    var formatted by remember(initial) { mutableStateOf(explicitExportHeader(initial)) }
    val title = possibleImportTitle(raw)
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val rows = if (preview) parseImportRows(raw, heading && title != null, formatted) else emptyList()
    val parseError = preview && rows.isEmpty()
    AlertDialog(
        onDismissRequest = {
            if (!busy) onDismiss()
        },
        title = { Text(stringResource(if (preview) R.string.import_preview else R.string.import_from_text)) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!preview) {
                    Text(stringResource(R.string.import_paste_explanation))
                    OutlinedTextField(
                        raw,
                        onValueChange = {
                            raw = it.take(20_001)
                        },
                        label = { Text(stringResource(R.string.import_text_label)) },
                        modifier = Modifier.fillMaxWidth().testTag("import-text"),
                        minLines = 3,
                        maxLines = 6
                    )
                } else {
                    if (title !=
                        null
                    ) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(
                                min = 48.dp
                            ).toggleable(heading, enabled = !busy, role = Role.Checkbox, onValueChange = {
                                heading =
                                    it
                                failed = false
                            }).padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(heading, null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.import_title_checkbox, title))
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().heightIn(
                            min = 48.dp
                        ).toggleable(formatted, enabled = !busy, role = Role.Checkbox, onValueChange = {
                            formatted =
                                it
                            failed = false
                        }).padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(formatted, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.import_formatted_checkbox))
                    }
                    if (parseError) {
                        Text(
                            stringResource(R.string.import_invalid),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("import-invalid").semantics {
                                liveRegion =
                                    LiveRegionMode.Polite
                            }
                        )
                    } else {
                        Text(
                            stringResource(R.string.import_confirm, listName, rows.size),
                            fontWeight = FontWeight.SemiBold
                        )
                        rows.forEach { row ->
                            Column(Modifier.fillMaxWidth()) {
                                Text((if (row.checked) "✓ " else "• ") + row.name)
                                val details = listOf(row.quantity, row.note).filter {
                                    it.isNotBlank()
                                }.joinToString(" · ")
                                if (details.isNotEmpty()) {
                                    Text(
                                        details,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    if (failed) Text(stringResource(R.string.operation_failed), color = MaterialTheme.colorScheme.error)
                    if (!fromShare) {
                        TextButton(enabled = !busy, onClick = {
                            preview = false
                            failed = false
                        }) { Text(stringResource(R.string.import_edit_text)) }
                    }
                }
            }
        },
        confirmButton = {
            if (preview) {
                TextButton(
                    enabled = rows.isNotEmpty() && !busy,
                    modifier = Modifier.testTag(
                        "import-confirm"
                    ),
                    onClick = {
                        busy =
                            true
                        failed = false
                        onImport(rows) { ok ->
                            busy = false
                            failed = !ok
                        }
                    }
                ) { Text(stringResource(R.string.import_items)) }
            } else {
                TextButton(enabled = raw.isNotBlank(), modifier = Modifier.testTag("import-preview"), onClick = {
                    heading = explicitExportHeader(raw)
                    formatted = heading
                    preview = true
                }) { Text(stringResource(R.string.import_preview)) }
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(name, {
                if (it.length <=
                    120
                ) {
                    name = it
                }
            }, label = {
                Text(stringResource(R.string.list_name))
            }, modifier = Modifier.testTag("list-name"), singleLine = true)
        },
        confirmButton = {
            TextButton(enabled = validName(name), onClick = { onSave(name) }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable private fun ItemEditDialog(row: ItemRow, onDismiss: () -> Unit, onSave: (String, String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(row.name) }
    var qty by rememberSaveable { mutableStateOf(row.quantity) }
    var note by rememberSaveable { mutableStateOf(row.note) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.edit_item)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, {
                if (it.length <=
                    120
                ) {
                    name = it
                }
            }, label = { Text(stringResource(R.string.item_name)) }, singleLine = true)
            OutlinedTextField(qty, {
                if (it.length <=
                    40
                ) {
                    qty = it
                }
            }, label = {
                Text(stringResource(R.string.quantity))
            }, modifier = Modifier.testTag("edit-quantity"), singleLine = true)
            OutlinedTextField(note, {
                if (it.length <=
                    240
                ) {
                    note = it
                }
            }, label = { Text(stringResource(R.string.note)) }, modifier = Modifier.testTag("edit-note"))
        }
    }, confirmButton = {
        TextButton(enabled = validName(name) && validText(qty, 40) && validText(note, 240), onClick = {
            onSave(name, qty, note)
        }) { Text(stringResource(R.string.save)) }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun ConfirmDialog(title: String, body: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(title)
        },
        text = { Text(body, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun PairDialog(onDismiss: () -> Unit, onPair: (String, String, String?, (Boolean) -> Unit) -> Unit) {
    var endpoint by rememberSaveable { mutableStateOf("http://10.0.2.2:8787") }
    var name by rememberSaveable { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var joining by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val valid =
        validEndpoint(endpoint, BuildConfig.DEBUG) != null && validDeviceName(name) &&
            (!joining || invite.trim().matches(Regex("[0-9a-f]{64}")))
    AlertDialog(onDismissRequest = {
        if (!busy) onDismiss()
    }, title = { Text(stringResource(R.string.share_live)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.development_sync_notice))
            if (failed) {
                Text(
                    stringResource(R.string.pair_failed),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics {
                        liveRegion =
                            LiveRegionMode.Polite
                    }
                )
            }
            OutlinedTextField(
                endpoint,
                {
                    if (it.length <=
                        500
                    ) {
                        endpoint = it
                    }
                },
                label = { Text(stringResource(R.string.test_endpoint)) },
                singleLine = true,
                isError =
                    validEndpoint(endpoint, BuildConfig.DEBUG) == null
            )
            OutlinedTextField(name, {
                if (it.length <=
                    80
                ) {
                    name = it
                }
            }, label = { Text(stringResource(R.string.device_name)) }, singleLine = true)
            Row(
                Modifier.fillMaxWidth().heightIn(
                    min = 48.dp
                ).toggleable(joining, role = Role.Checkbox, onValueChange = {
                    joining = it
                }),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(joining, null)
                Text(stringResource(R.string.join_household))
            }
            if (joining) {
                OutlinedTextField(invite, {
                    if (it.length <=
                        80
                    ) {
                        invite = it
                    }
                }, label = { Text(stringResource(R.string.invite_code)) }, singleLine = true)
            }
        }
    }, confirmButton = {
        TextButton(enabled = valid && !busy, onClick = {
            busy = true
            failed = false
            onPair(endpoint, name, invite.trim().takeIf { joining }) { ok ->
                busy =
                    false
                failed = !ok
            }
        }) {
            Text(stringResource(if (joining) R.string.join_household else R.string.create_household))
        }
    }, dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}
