package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val MAX_RECENT_SEARCH_ITEMS = 10

/**
 * Cross-platform contract for persisting per-machine recent search queries.
 * Android and Desktop supply persistent implementations; UI defaults to [InMemoryRecentSearchStore].
 */
interface RecentSearchStoreContract {
    val searches: StateFlow<Map<String, List<String>>>
    fun load() {}
    fun remember(environmentId: String, query: String)
    fun remove(environmentId: String, query: String) {}
    fun clear(environmentId: String)
}

/** Lightweight in-memory default store used before a platform store is wired in (and in previews/tests). */
internal class InMemoryRecentSearchStore : RecentSearchStoreContract {
    private val _searches = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    override val searches: StateFlow<Map<String, List<String>>> = _searches.asStateFlow()

    override fun remember(environmentId: String, query: String) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return
        val current = _searches.value[environmentId].orEmpty()
        val next = (listOf(cleaned) + current.filterNot { it.equals(cleaned, ignoreCase = true) })
            .take(MAX_RECENT_SEARCH_ITEMS)
        _searches.value = _searches.value + (environmentId to next)
    }

    override fun remove(environmentId: String, query: String) {
        val current = _searches.value[environmentId].orEmpty()
        val next = current.filterNot { it == query }
        _searches.value = if (next.isEmpty()) _searches.value - environmentId else _searches.value + (environmentId to next)
    }

    override fun clear(environmentId: String) {
        _searches.value = _searches.value - environmentId
    }
}

/** Per-machine recent search history handle bound to [environmentId]. */
@Stable
internal class RecentSearches(
    private val store: RecentSearchStoreContract,
    private val all: State<Map<String, List<String>>>,
    private val environmentId: String?,
) {
    val queries: List<String> get() = environmentId?.let { all.value[it] }.orEmpty()

    fun load() { if (environmentId != null) store.load() }
    fun remember(query: String) { if (environmentId != null && query.isNotBlank()) store.remember(environmentId, query) }
    fun remove(query: String) { if (environmentId != null) store.remove(environmentId, query) }
    fun clear() { if (environmentId != null) store.clear(environmentId) }
}

/** Remembers a [RecentSearches] handle backed by [store] (or a session-scoped in-memory fallback). */
@Composable
internal fun rememberRecentSearches(
    environmentId: String?,
    store: RecentSearchStoreContract? = null,
): RecentSearches {
    val fallback = remember { InMemoryRecentSearchStore() }
    val activeStore = store ?: fallback
    val all = activeStore.searches.collectAsState()
    return remember(environmentId, activeStore) { RecentSearches(activeStore, all, environmentId) }
}

/** Stateless UI state bundle for recent search surfaces when passing down through hot screens. */
@Immutable
internal data class RecentSearchesUi(
    val queries: List<String> = emptyList(),
    val onPick: (String) -> Unit = {},
    val onRemember: ((String) -> Unit)? = null,
    val onRemove: ((String) -> Unit)? = null,
    val onClear: () -> Unit = {},
)

private val RecentSearchCardShape = RoundedCornerShape(16.dp)
private val RecentSearchPillShape = RoundedCornerShape(18.dp)

/**
 * Shown under an open, empty search field: soft card list with clock icon, optional per-item
 * remove button, rolling query count badge, and clear-all action.
 */
@Composable
internal fun RecentSearchList(
    queries: List<String>,
    pick: (String) -> Unit,
    clear: () -> Unit,
    modifier: Modifier = Modifier,
    onRemove: ((String) -> Unit)? = null,
) {
    val c = Tf.colors
    val animationsOff = rememberAnimationsOff()
    AnimatedVisibility(
        visible = queries.isNotEmpty(),
        modifier = modifier,
        enter = if (animationsOff) EnterTransition.None else fadeIn() + expandVertically(TfMotion.SpatialIntSizeSpring),
        exit = if (animationsOff) ExitTransition.None else fadeOut() + shrinkVertically(TfMotion.SpatialIntSizeSpring),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 0.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionLabel(tr("Recent searches", "最近搜索"), Modifier.semantics { heading() })
                Surface(
                    shape = CircleShape,
                    color = c.s2,
                    contentColor = c.muted,
                ) {
                    RollingNumberText(
                        value = queries.size,
                        style = TrefoilType.meta.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = c.muted,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                    )
                }
                Box(Modifier.weight(1f))
                TextButton(
                    onClick = clear,
                    modifier = Modifier.tactileSpringPress(pressedScale = 0.95f),
                ) {
                    Text(
                        tr("Clear", "清空历史"),
                        style = TrefoilType.meta.copy(fontWeight = FontWeight.Medium),
                        color = c.muted,
                    )
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RecentSearchCardShape)
                    .background(c.s1),
            ) {
                queries.forEachIndexed { index, query ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp)
                            .tactileSpringPress(pressedScale = 0.985f)
                            .focusRing()
                            .handPointer()
                            .clickable(
                                onClickLabel = tr("Search again", "再次搜索"),
                                role = Role.Button,
                            ) { pick(query) }
                            .padding(start = 14.dp, end = if (onRemove != null) 6.dp else 14.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            Modifier
                                .size(26.dp)
                                .background(c.s2, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(TfIcons.Clock, null, Modifier.size(13.dp), tint = c.muted)
                        }
                        Text(
                            query,
                            modifier = Modifier.weight(1f),
                            style = TrefoilType.preview,
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (onRemove != null) {
                            val removeLabel = tr("Remove $query", "移除“$query”")
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .handPointer()
                                    .clickable(role = Role.Button) { onRemove(query) }
                                    .semantics { contentDescription = removeLabel },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(TfIcons.Close, null, Modifier.size(14.dp), tint = c.muted)
                            }
                        }
                    }
                    if (index < queries.lastIndex) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 50.dp, end = 14.dp)
                                .height(0.5.dp)
                                .background(c.line.copy(alpha = 0.55f)),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact horizontal capsule strip for recent search queries, styled to blend softly
 * over both solid themes and translucent glass wallpapers.
 */
@Composable
internal fun RecentSearchChips(
    queries: List<String>,
    pick: (String) -> Unit,
    clear: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (queries.isEmpty()) return
    val c = Tf.colors
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        queries.forEach { query ->
            Surface(
                onClick = { pick(query) },
                shape = RecentSearchPillShape,
                color = c.s2,
                contentColor = c.text,
                modifier = Modifier
                    .tactileSpringPress(pressedScale = 0.94f)
                    .focusRing(RecentSearchPillShape)
                    .handPointer(),
            ) {
                Row(
                    Modifier
                        .heightIn(min = 32.dp)
                        .padding(horizontal = 11.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(TfIcons.Clock, null, Modifier.size(12.dp), tint = c.muted)
                    Text(
                        query,
                        style = TrefoilType.meta.copy(fontSize = 12.5.sp),
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (clear != null) {
            Surface(
                onClick = clear,
                shape = RecentSearchPillShape,
                color = c.s1,
                contentColor = c.muted,
                modifier = Modifier
                    .tactileSpringPress(pressedScale = 0.94f)
                    .focusRing(RecentSearchPillShape)
                    .handPointer(),
            ) {
                Row(
                    Modifier
                        .heightIn(min = 32.dp)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(TfIcons.Close, null, Modifier.size(12.dp), tint = c.muted)
                    Text(
                        tr("Clear", "清空"),
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
