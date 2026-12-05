package com.tajchert.trefoil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.tajchert.trefoil.core.model.UsageAccessAnswer

// Copy follows T3 Code mobile `UsageAccessCard.tsx` (MIT; see protocol/T3-LICENSE.txt).

/**
 * Asks before T3 reads an agent's usage files or sign-in. It stays until every agent is answered. Each agent has a switch
 * (on = allow); "Allow" saves the selection (unselected agents are denied) and "Don't allow" denies all.
 */
@Composable
internal fun UsageAccessCard(
    prompts: List<UsageAccessPrompt>, saving: Boolean, error: String?, onAnswer: (List<UsageAccessAnswer>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tf.colors
    var declined by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    fun answers(allowSelected: Boolean) = prompts.map { UsageAccessAnswer(it.request.instanceId, it.request.driver, allowSelected && it.request.instanceId !in declined) }
    Surface(modifier.fillMaxWidth().testTag("usage-access-card"), shape = RoundedCornerShape(16.dp), color = c.s1, border = BorderStroke(1.dp, c.line)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Show agent usage?", "是否显示 Agent 用量？"), style = TrefoilType.rowTitle, color = c.text)
            Text(tr("T3 Code reads these from each agent on the host, system-wide. Pick which agents to allow.", "T3 Code 会从主机上的各个 Agent 读取全局用量数据。请选择允许读取的 Agent。"), style = TrefoilType.meta, color = c.muted)
            prompts.forEach { prompt ->
                val allowed = prompt.request.instanceId !in declined
                val switchDesc = tr("Allow usage access for ${prompt.label}", "允许读取 ${prompt.label} 的用量")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ProviderMark(prompt.request.driver, null, Modifier.size(22.dp))
                    Column(Modifier.weight(1f)) {
                        Text(prompt.label, style = TrefoilType.rowTitle, color = c.text)
                        Text(prompt.reads, style = TrefoilType.meta, color = c.muted)
                    }
                    Switch(allowed, { on -> declined = if (on) declined - prompt.request.instanceId else (declined + prompt.request.instanceId).distinct() },
                        Modifier.semantics { contentDescription = switchDesc }, enabled = !saving)
                }
            }
            Text(tr("You can change this for each agent in T3 Code's web or desktop Settings → Providers.", "你也可以在 T3 Code 网页端或桌面端的“设置 → 提供商”中随时更改各 Agent 的权限。"), style = TrefoilType.meta, color = c.muted)
            error?.let { Text(it, style = TrefoilType.meta, color = c.red) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button({ onAnswer(answers(true)) }, Modifier.testTag("usage-access-allow"), enabled = !saving && prompts.any { it.request.instanceId !in declined },
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)) { Text(tr("Allow", "允许")) }
                OutlinedButton({ onAnswer(answers(false)) }, Modifier.testTag("usage-access-deny"), enabled = !saving) { Text(tr("Don't allow", "不允许")) }
                if (saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
    }
}
