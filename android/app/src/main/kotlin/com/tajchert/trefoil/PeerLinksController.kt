/* Shared PeerLinks controller for Android and Desktop, modeled after T3 Code `LinkedEnvironmentsSettings.tsx`
 * and `client-runtime/src/state/{peerLinks,peerPairingCode}.ts` (MIT).
 * Copyright (c) 2026 T3 Tools Inc. See licenses/T3-Code-MIT.txt.
 */
package com.tajchert.trefoil

import androidx.compose.runtime.Immutable
import com.tajchert.trefoil.core.model.ConnectionStatus
import com.tajchert.trefoil.core.model.PeerLinkAccess
import com.tajchert.trefoil.core.model.PeerLinkCreateRequest
import com.tajchert.trefoil.core.model.PeerLinkRefused
import com.tajchert.trefoil.core.model.PeerLinkSummary
import com.tajchert.trefoil.core.model.PeerPairingCodeUnavailable
import com.tajchert.trefoil.core.model.SavedEnvironment
import com.tajchert.trefoil.core.model.TrefoilClient
import com.tajchert.trefoil.core.model.normalizePeerOrigin
import com.tajchert.trefoil.core.model.peerLinkCandidateUrls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class PeerLinksBanner(
    val message: String,
    val isError: Boolean = false,
    /** When automatic minting fails for a saved machine, pre-fill manual fallback for this machine. */
    val fallbackEnvironmentId: String? = null,
    val fallbackUrl: String? = null,
)

@Immutable
data class PeerLinksUiState(
    val environmentId: String? = null,
    val links: List<PeerLinkSummary> = emptyList(),
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val loadError: String? = null,
    val busyTargets: Set<String> = emptySet(),
    val manualBusy: Boolean = false,
    val banner: PeerLinksBanner? = null,
)

/**
 * Manages linked environments (`peerLinks.*`) for the currently connected host, including one-tap
 * automatic single-way or bidirectional linking between saved machines via `POST /api/auth/pairing-token`.
 * Pairing codes stay strictly in local memory and RPC payloads — never logged or stored.
 */
class PeerLinksController(
    private val scope: CoroutineScope,
    private val client: TrefoilClient,
    private val withTargetClient: suspend (SavedEnvironment, suspend (TrefoilClient) -> Unit) -> Unit,
    private val directEndpointUrlsOf: (String) -> List<String> = { emptyList() },
    private val onLinksChanged: () -> Unit = {},
) {
    private val _state = MutableStateFlow(PeerLinksUiState())
    val state: StateFlow<PeerLinksUiState> = _state.asStateFlow()

    init {
        scope.launch {
            client.state
                .map {
                    Triple(
                        it.environment?.id,
                        it.connection == ConnectionStatus.Connected,
                        it.peerLinksSupported && it.canReadAccess,
                    )
                }
                .distinctUntilChanged()
                .collect { (environmentId, connected, readable) ->
                    _state.update { prev ->
                        if (prev.environmentId != environmentId || !connected || !readable) {
                            PeerLinksUiState(environmentId = environmentId)
                        } else {
                            prev
                        }
                    }
                }
        }
    }

    fun clearBanner() {
        _state.update { it.copy(banner = null) }
    }

    /** Loads `peerLinks.list` for the currently connected machine. */
    fun refresh(force: Boolean = true) {
        val currentClient = client.state.value
        val envId = currentClient.environment?.id ?: return
        if (currentClient.connection != ConnectionStatus.Connected) return
        if (!currentClient.peerLinksSupported || !currentClient.canReadAccess) return
        val before = _state.value
        if (before.loading && before.environmentId == envId) return
        if (!force && before.loaded && before.environmentId == envId) return
        _state.update {
            it.copy(
                environmentId = envId,
                loading = true,
                loadError = null,
            )
        }
        scope.launch {
            try {
                val links = client.listPeerLinks()
                _state.update { s ->
                    if (s.environmentId == envId) {
                        s.copy(links = links, loading = false, loaded = true, loadError = null)
                    } else s
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { s ->
                    if (s.environmentId == envId) {
                        s.copy(loading = false, loadError = e.message ?: "无法加载设备互联列表。")
                    } else s
                }
            }
        }
    }

    /**
     * One-tap link from the current host to [target] (and optionally back from [target] to the current host).
     * Automatically mints fresh one-use pairing codes over authenticated sessions without leaving Temu3Code.
     */
    fun linkSavedMachine(
        target: SavedEnvironment,
        access: PeerLinkAccess,
        bidirectional: Boolean,
    ) {
        val sourceState = client.state.value
        val sourceEnv = sourceState.environment ?: return
        if (sourceState.connection != ConnectionStatus.Connected) {
            setBanner("请先连接到当前设备。", isError = true)
            return
        }
        if (!sourceState.peerLinksSupported) {
            setBanner("当前服务端未启用设备互联功能。", isError = true)
            return
        }
        if (!sourceState.canWriteAccess) {
            setBanner("当前会话缺少 access:write 权限，无法修改设备互联。", isError = true)
            return
        }
        if (target.id == sourceEnv.id) return
        if (!claimBusyTarget(target.id)) return

        scope.launch {
            try {
                var linkedLabel = target.name
                var backError: String? = null
                var backLinked = false

                withTargetClient(target) { targetClient ->
                    val targetDirect = targetClient.state.value.directEndpointUrls.ifEmpty {
                        directEndpointUrlsOf(target.id)
                    }
                    val targetUrls = peerLinkCandidateUrls(target, targetDirect)
                    if (targetUrls.isEmpty()) {
                        throw PeerLinkRefused(
                            "「${target.name}」目前只有本地回环或 SSH 隧道地址，另一台电脑无法直连它。请在下方手动输入它的 HTTPS 或 Tailscale 地址并粘贴配对码。",
                        )
                    }
                    val forwardCode = targetClient.mintPeerPairingCode(access)
                    val forwardResult = client.createPeerLink(
                        PeerLinkCreateRequest(
                            url = targetUrls.first(),
                            alternateUrls = targetUrls.drop(1),
                            pairingCode = forwardCode,
                            access = access,
                            expectedEnvironmentId = target.id,
                            expectedLabel = target.name,
                        ),
                    )
                    linkedLabel = forwardResult.label.ifBlank { target.name }

                    if (bidirectional && forwardResult.environmentId == target.id) {
                        val sourceUrls = peerLinkCandidateUrls(sourceEnv, client.state.value.directEndpointUrls)
                        when {
                            sourceUrls.isEmpty() -> {
                                backError = "当前设备「${sourceEnv.name}」没有可供对端直连的 HTTPS 或 Tailscale 地址。"
                            }
                            !targetClient.state.value.peerLinksSupported -> {
                                backError = "「${target.name}」未启用设备互联。"
                            }
                            !targetClient.state.value.canWriteAccess -> {
                                backError = "你在「${target.name}」上的会话缺少 access:write 权限。"
                            }
                            !client.state.value.peerLinkPairingCodesSupported -> {
                                backError = "当前设备「${sourceEnv.name}」的服务端版本不支持自动生成互联配对码。"
                            }
                            else -> {
                                try {
                                    val reverseCode = client.mintPeerPairingCode(access)
                                    targetClient.createPeerLink(
                                        PeerLinkCreateRequest(
                                            url = sourceUrls.first(),
                                            alternateUrls = sourceUrls.drop(1),
                                            pairingCode = reverseCode,
                                            access = access,
                                            expectedEnvironmentId = sourceEnv.id,
                                            expectedLabel = sourceEnv.name,
                                        ),
                                    )
                                    backLinked = true
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    backError = e.message ?: "反向互联失败。"
                                }
                            }
                        }
                    }
                }

                val banner = when {
                    backLinked -> PeerLinksBanner(
                        message = "已双向打通「${sourceEnv.name}」⇄「$linkedLabel」，现在可以随时互迁对话。",
                        isError = false,
                    )
                    backError != null -> PeerLinksBanner(
                        message = "已建立「${sourceEnv.name}」→「$linkedLabel」互联，但反向互联未完成：$backError",
                        isError = false,
                    )
                    else -> PeerLinksBanner(
                        message = "已互联「$linkedLabel」，现在可以把对话迁移到该设备。",
                        isError = false,
                    )
                }
                _state.update { it.copy(banner = banner) }
                onLinksChanged()
                refresh(force = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PeerPairingCodeUnavailable) {
                val fallbackUrls = peerLinkCandidateUrls(target, directEndpointUrlsOf(target.id))
                _state.update {
                    it.copy(
                        banner = PeerLinksBanner(
                            message = "无法在「${target.name}」上自动生成配对码：${e.message ?: "请手动粘贴配对码"}",
                            isError = true,
                            fallbackEnvironmentId = target.id,
                            fallbackUrl = fallbackUrls.firstOrNull(),
                        ),
                    )
                }
            } catch (e: PeerLinkRefused) {
                val fallbackUrls = peerLinkCandidateUrls(target, directEndpointUrlsOf(target.id))
                _state.update {
                    it.copy(
                        banner = PeerLinksBanner(
                            message = e.message ?: "互联「${target.name}」失败。",
                            isError = true,
                            fallbackEnvironmentId = target.id,
                            fallbackUrl = fallbackUrls.firstOrNull(),
                        ),
                    )
                }
            } catch (e: Exception) {
                val fallbackUrls = peerLinkCandidateUrls(target, directEndpointUrlsOf(target.id))
                _state.update {
                    it.copy(
                        banner = PeerLinksBanner(
                            message = "连接「${target.name}」失败（${e.message ?: "设备离线或不可达"}）。若目标机在线，可在下方手动填写地址与配对码互联。",
                            isError = true,
                            fallbackEnvironmentId = target.id,
                            fallbackUrl = fallbackUrls.firstOrNull(),
                        ),
                    )
                }
            } finally {
                releaseBusyTarget(target.id)
            }
        }
    }

    /** Manually links the current host to an address using a pasted `t3 pair` pairing code. */
    fun linkManual(
        rawUrls: String,
        pairingCode: String,
        access: PeerLinkAccess,
        expectedEnvironmentId: String? = null,
        expectedLabel: String? = null,
        onSuccess: () -> Unit = {},
    ) {
        val origins = rawUrls
            .split(',', '\n', ';')
            .mapNotNull(::normalizePeerOrigin)
            .distinct()
        if (origins.isEmpty()) {
            setBanner("请输入有效的 http:// 或 https:// 地址（建议使用 HTTPS 或 Tailscale 地址）。", isError = true)
            return
        }
        val cleanCode = pairingCode.trim()
        if (cleanCode.isEmpty()) {
            setBanner("请输入目标设备上的配对码（在目标机执行 t3 pair 或从设置复制）。", isError = true)
            return
        }
        var started = false
        _state.update {
            if (it.manualBusy) it
            else {
                started = true
                it.copy(manualBusy = true, banner = null)
            }
        }
        if (!started) return

        scope.launch {
            try {
                val linked = client.createPeerLink(
                    PeerLinkCreateRequest(
                        url = origins.first(),
                        alternateUrls = origins.drop(1),
                        pairingCode = cleanCode,
                        access = access,
                        expectedEnvironmentId = expectedEnvironmentId,
                        expectedLabel = expectedLabel,
                    ),
                )
                _state.update {
                    it.copy(
                        manualBusy = false,
                        banner = PeerLinksBanner(
                            message = "已互联「${linked.label}」，现在可以在对话菜单中选择迁移至该设备。",
                            isError = false,
                        ),
                    )
                }
                onSuccess()
                onLinksChanged()
                refresh(force = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        manualBusy = false,
                        banner = PeerLinksBanner(
                            message = e.message ?: "手动互联失败，请检查地址、配对码与网络连通性。",
                            isError = true,
                        ),
                    )
                }
            }
        }
    }

    /** Removes an existing peer link from the currently connected host. */
    fun unlink(environmentId: String, label: String) {
        if (!claimBusyTarget(environmentId)) return
        scope.launch {
            try {
                val result = client.removePeerLink(environmentId)
                val msg = when {
                    !result.removed -> "「$label」已经不在互联列表中。"
                    result.endedThere == false -> "已在本机移除「$label」（对端离线或未响应撤销，可稍后在对端设置里清理）。"
                    else -> "已解除与「$label」的互联。"
                }
                _state.update {
                    it.copy(
                        links = it.links.filterNot { link -> link.environmentId == environmentId },
                        banner = PeerLinksBanner(message = msg, isError = false),
                    )
                }
                onLinksChanged()
                refresh(force = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setBanner(e.message ?: "解绑「$label」失败。", isError = true)
            } finally {
                releaseBusyTarget(environmentId)
            }
        }
    }

    private fun claimBusyTarget(id: String): Boolean {
        var claimed = false
        _state.update {
            if (id in it.busyTargets) it
            else {
                claimed = true
                it.copy(busyTargets = it.busyTargets + id, banner = null)
            }
        }
        return claimed
    }

    private fun releaseBusyTarget(id: String) {
        _state.update { it.copy(busyTargets = it.busyTargets - id) }
    }

    private fun setBanner(message: String, isError: Boolean) {
        _state.update { it.copy(banner = PeerLinksBanner(message = message, isError = isError)) }
    }
}
