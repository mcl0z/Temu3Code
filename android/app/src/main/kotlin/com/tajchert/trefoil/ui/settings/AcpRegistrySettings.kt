package com.tajchert.trefoil.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import com.tajchert.trefoil.core.model.*
import com.tajchert.trefoil.core.session.*
import com.tajchert.trefoil.ui.SectionLabel
import com.tajchert.trefoil.ui.Tf
import com.tajchert.trefoil.ui.l10n
import com.tajchert.trefoil.ui.tr
import java.net.URI

@Composable
internal fun HostPanel.Registry(state: ClientState) {
    SectionLabel(tr("Find an ACP agent","查找 ACP 代理"))
    SettingsCard {
        var query by remember { mutableStateOf("") }
        ToolField(tr("Agent name","代理名称"),query) { query = it.take(120) }
        key(query) {
            var agents by remember { mutableStateOf<List<AcpAgent>?>(null) }
            Run(tr("Search registry","搜索注册表"),task = { ServerTools.search(query.trim()) }) {
                agents = it
                if (it.isEmpty()) l10n("No matches","未找到代理") else ""
            }
            agents?.forEach { agent -> key(agent.id, agent.version) {
                HorizontalDivider(color = Tf.colors.line)
                SettingsInfoRow(agent.name, agent.version)
                ToolNote(agent.id + " · " + agent.distribution + " · " + agent.integrity)
                if (state.canManageProviders) {
                    Run(tr("Prepare agent","准备代理"),warning = tr(
                        "Prepare ${agent.id} (${agent.distribution}) on this host. This can download third-party software. Only continue if you trust the publisher.",
                        "在主机准备 ${agent.id}（${agent.distribution}），可能下载第三方软件。仅在信任发布者时继续。"),
                        task = { ServerTools.prepare(agent) }) { l10n("Prepared version","已准备版本") + " " + it }
                    if (agent.distribution == "binary") Run(tr("Uninstall managed binary","卸载托管程序"),
                        warning = tr("Remove the managed binary for ${agent.id}?","移除 ${agent.id} 的托管程序？"),
                        task = { ServerTools.uninstall(agent) }) { resultLabel(it) }
                }
            } }
        }
    }
    SectionLabel(tr("Registered agents","已配置代理"))
    val agents = state.providers.filter { it.enabled && (it.driver == "acpRegistry" || it.canListNativeSessions || it.canConfigureAcp || it.pendingAcpLoginId != null) }
    if (agents.isEmpty()) ToolNote(tr("No configured agents advertise ACP services.","当前没有提供 ACP 服务的已配置代理。"))
    for (agent in agents) key(agent.instanceId,agent.pendingAcpLoginId) {
        SettingsCard {
            var expanded by remember { mutableStateOf(false) }
            OutlinedButton(onClick = { expanded = !expanded }) { Text(agent.displayName ?: agent.instanceId) }
            if (expanded) AgentControls(state,agent)
        }
    }
}

@Composable
private fun HostPanel.AgentControls(state: ClientState, agent: ProviderInstance) {
    val id = agent.instanceId
    if (state.canManageProviders) {
        val login = runner.pendingLogin(env.id,id)
        if (login != null) {
            val handler = LocalUriHandler.current
            var failed by remember(login.url) { mutableStateOf(false) }
            var opened by remember(login.url) { mutableStateOf(false) }
            if (failed) ToolNote(tr("Could not open the sign-in page.","无法打开登录页面。"))
            val domain = URI(login.url).host
            ToolNote(tr("Sign-in domain","登录域名") + " · " + domain)
            OutlinedButton(onClick = {
                try {
                    handler.openUri(login.url)
                    failed = false
                    opened = true
                } catch (e: Exception) {
                    failed = true
                    opened = false
                    if (desktop) errorTag = e.javaClass.simpleName.takeIf { it.matches(Regex("[A-Za-z_][A-Za-z0-9_]{0,63}")) }
                }
            }) { Text(tr("Open sign-in page","打开登录页面")) }
            Run(tr("Confirm sign-in","确认登录"),opened,tr("Confirm the pending request for $id at $domain?",
                "确认 $id 在 $domain 的待处理登录请求？"),{ ServerTools.accept(login) }) { resultLabel(it) }
        }
        if (agent.canLogoutAcp) Run(tr("Sign out","退出登录"),warning = tr("Sign out of $id on this machine?","在本机退出 $id？"),
            task = { ServerTools.logout(id) }) { resultLabel(it) }
    }
    if (!agent.canListNativeSessions && !agent.canConfigureAcp) return
    var projectId by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    val project = state.projects.firstOrNull { it.id == projectId }
    OutlinedButton(enabled = state.projects.isNotEmpty(), onClick = { picking = true }) {
        Text(project?.title ?: tr("Choose a project","选择项目"))
    }
    if (picking) ProjectPicker(state.projects,projectId,onDismiss = { picking = false }) {
        projectId = it
        picking = false
    }
    if (project == null) return
    key(project.id,project.path) {
        if (agent.canListNativeSessions) Sessions(id,project,state.canWriteThreads)
        if (agent.canConfigureAcp) {
            var providers by remember { mutableStateOf<List<AcpProvider>?>(null) }
            Run(tr("List connections","查询服务配置"),task = { ServerTools.providers(id,project.id) }) {
                providers = it
                if (it.isEmpty()) l10n("No configurable providers","没有可配置的服务") else ""
            }
            providers?.forEach { provider -> key(provider) {
                ProviderEditor(id,project.id,provider,state.canManageProviders) { providers = null }
            } }
        }
    }
}

@Composable
private fun HostPanel.Sessions(id: String, project: Project, writable: Boolean) {
    var page by remember { mutableStateOf<AcpPage?>(null) }
    var cursor by remember { mutableStateOf<String?>(null) }
    key(cursor) {
        Run(tr("Load sessions","读取会话"),task = { ServerTools.sessions(id,project.id,null) }) {
            page = it; cursor = null; if (it.rows.isEmpty()) l10n("No sessions","暂无会话") else ""
        }
        val current = page
        if (current != null) {
            var limit by remember(current) { mutableIntStateOf(12) }
            for (session in current.rows.take(limit)) key(session.id) {
                HorizontalDivider(color = Tf.colors.line)
                val title = session.title ?: session.id
                ToolNote(title)
                if (session.imported) ToolNote(tr("Imported","已导入"))
                if (writable && current.canImport && !session.imported) {
                    Run(tr("Import session","导入会话"),warning = tr("Import $title into ${project.title}?","将 $title 导入 ${project.title}？"),
                        task = { ServerTools.importSession(id,project.id,session) }) {
                        page = current.copy(rows = current.rows.map { row -> if (row.id == session.id) row.copy(imported = true, linked = true) else row })
                        ""
                    }
                }
                if (writable && current.canDelete && !session.linked && !session.imported) {
                    Run(tr("Delete native session","删除原生会话"),warning = tr(
                        "Permanently delete $title from $id in ${project.title}? This cannot be undone.",
                        "永久删除 ${project.title} 下 $id 的原生会话 $title？此操作无法撤销。"),
                        task = { ServerTools.deleteSession(id,project.id,session) }) {
                        if (it) page = current.copy(rows = current.rows.filterNot { row -> row.id == session.id })
                        resultLabel(it)
                    }
                }
            }
            if (current.rows.size > limit) TextButton(onClick = { limit += 12 }) { Text(tr("Show more","显示更多")) }
            else current.cursor?.takeIf { it != cursor }?.let { next ->
                Run(tr("Next page","下一页"),task = { ServerTools.sessions(id,project.id,next) }) {
                    cursor = next; page = it; ""
                }
            }
        }
    }
}

@Composable
private fun HostPanel.ProviderEditor(id: String, project: String, provider: AcpProvider, writable: Boolean, reset: () -> Unit) {
    SettingsInfoRow(provider.id,if (provider.active) tr("Configured","已配置") else tr("Not configured","未配置"))
    if (!writable) return
    var editing by remember { mutableStateOf(false) }
    if (provider.protocols.isNotEmpty()) TextButton(onClick = { editing = !editing }) { Text(tr("Configure","配置")) }
    if (editing) {
        var protocol by remember { mutableStateOf(provider.protocols.first()) }
        var url by remember { mutableStateOf("") }
        var token by remember { mutableStateOf("") }
        var menu by remember { mutableStateOf(false) }
        Box {
            OutlinedButton(onClick = { menu = true }) { Text(protocol) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                provider.protocols.forEach { type -> DropdownMenuItem(text = { Text(type) },onClick = { protocol = type; menu = false }) }
            }
        }
        ToolField(tr("Base URL","服务地址"),url) { url = it; token = "" }
        ToolField(tr("Bearer token (optional, HTTPS only)","Bearer 令牌（可选，仅 HTTPS）"),token,true) { token = it }
        val destination = ServerTools.validEndpoint(url.trim())
        if (url.isNotBlank() && destination == null) ToolNote(tr("Use HTTP(S) without credentials, query or fragment.","请填写不含凭据、查询参数或片段的 HTTP(S) 地址。"))
        Run(tr("Save connection","保存连接"),destination != null,tr(
            "Replace the configuration for ${provider.id} with $protocol at $destination? Credentials will be sent to the connected host.",
            "将 ${provider.id} 配置替换为 $protocol（$destination）？凭据将发送至当前连接的主机。"),
            { ServerTools.configure(id,project,provider,protocol,url.trim(),token.trim()).also { token = "" } }) {
            if (it) reset()
            resultLabel(it)
        }
    }
    if (provider.active && !provider.required) Run(tr("Disable connection","禁用连接"),warning = tr(
        "Disable ${provider.id} for $id?","禁用 $id 的 ${provider.id} 连接？"),
        task = { ServerTools.disable(id,project,provider) }) { if (it) reset(); resultLabel(it) }
}
