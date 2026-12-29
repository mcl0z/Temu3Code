package com.tajchert.trefoil.ui.settings

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import com.tajchert.trefoil.core.session.HostField
import com.tajchert.trefoil.ui.tr
import kotlinx.serialization.json.*

/** Keep the form and advanced editor on the same draft, including optional fields not edited here. */
@Composable
internal fun HostSettingForm(field: HostField, value: String, update: (String) -> Unit) {
    val parsed = remember(value) { runCatching { Json.parseToJsonElement(value) }.getOrNull() }
    val fields = parsed as? JsonObject ?: JsonObject(emptyMap())
    val list = parsed as? JsonArray ?: JsonArray(emptyList())
    fun change(k: String, v: JsonElement?) {
        update(JsonObject(if (v == null) fields - k else fields + (k to v)).toString())
    }
    @Composable fun input(k: String, label: String, number: Boolean = false, secret: Boolean = false) {
        val item = fields[k]
        if (item == null || item is JsonPrimitive) {
            ToolField(label, (item as? JsonPrimitive)?.contentOrNull.orEmpty(), secret) { next ->
                val n = if (number) next.toBigDecimalOrNull() else null
                change(k, when {
                    next.isEmpty() -> null
                    n != null && n.toString() == next -> JsonPrimitive(n)
                    else -> JsonPrimitive(next)
                })
            }
        }
    }
    when (field) {
        HostField.Prices -> {
            ToolNote(tr("Price per million tokens. Blank cache rates use the input rate.", "每百万 token 单价。缓存价格留空时使用输入单价。"))
            input("inputCostPerMillionTokens", tr("Input", "输入单价"), true)
            input("outputCostPerMillionTokens", tr("Output", "输出单价"), true)
            input("cacheReadCostPerMillionTokens", tr("Cache read", "缓存读取"), true)
            input("cacheWriteCostPerMillionTokens", tr("Cache write", "缓存写入"), true)
        }
        HostField.PostProcess -> {
            input("instanceId", tr("Provider instance ID","供应商实例 ID"))
            input("model", tr("Model ID","模型 ID"))
            TextButton(onClick = { update("null") }) { Text(tr("Reset model", "重置模型")) }
        }
        HostField.Ssh, HostField.Eas, HostField.Simlock -> {
            input("label", tr("Device label","设备名称"))
            when (field) {
                HostField.Ssh -> {
                    input("target", "SSH · user@host")
                    input("port", tr("Port","端口"), true)
                    input("identityFile", tr("Key file path on host","主机密钥文件路径"))
                }
                HostField.Eas -> {
                    input("appId","App ID")
                    input("accessToken",tr("New access token","新访问令牌"),secret = true)
                    input("maxSessionMinutes",tr("Session limit (minutes)","会话上限（分钟）"),true)
                    input("idleMinutes",tr("Idle timeout (minutes)","空闲上限（分钟）"),true)
                    input("maxConcurrentSessions",tr("Concurrent sessions","并发会话数"),true)
                }
                else -> {
                    input("gatewayUrl",tr("Gateway URL","网关地址"))
                    input("agentToken",tr("New agent token","新代理令牌"),secret = true)
                    input("maxLeases",tr("Maximum leases","最大租用数"),true)
                    input("maxLeaseMinutes",tr("Lease limit (minutes)","租用上限（分钟）"),true)
                }
            }
        }
        HostField.Limits -> {
            SettingsSegmentedSelector(listOf("http" to "HTTP", "cliproxy" to "CLIProxy"),
                (fields["kind"] as? JsonPrimitive)?.content.orEmpty(), { change("kind", JsonPrimitive(it)) })
            input("label", tr("Label","名称"))
            input("url", "URL")
            input("managementKey", tr("Management key","管理密钥"), secret = true)
            ToolNote(tr("For replacement, enter the key again or explicitly clear it in JSON.", "替换已有条目时需重新输入密钥，或在 JSON 中明确将密钥置空。"))
        }
        HostField.Secrets -> {
            input("kind",tr("Provider kind","服务类型"))
            input("label",tr("Label","名称"))
            ToolNote(tr("Add provider-specific config in JSON.", "服务专用配置请在 JSON 中填写。"))
        }
        HostField.Cleanup -> {
            val mode = (fields["mode"] as? JsonPrimitive)?.content ?: "inherit"
            SettingsSegmentedSelector(listOf("inherit" to tr("Inherit","继承"), "off" to tr("Off","关闭"), "custom" to tr("Custom","自定义")),
                mode, { update(when(it) {
                    "inherit" -> "null"
                    "off" -> """{"mode":"off"}"""
                    else -> """{"mode":"custom","rules":{}}"""
                }) })
            if (mode == "custom") {
                val rules = fields["rules"] as? JsonObject ?: JsonObject(emptyMap())
                fun rule(k: String, v: JsonElement) = change("rules", JsonObject(rules + (k to v)))
                for ((key,label) in listOf("worktreeAfterDays" to tr("Keep days","保留天数"),
                    "worktreeSettledAfterDays" to tr("Settled days","已收拢保留天数"))) {
                    ToolField(label, (rules[key] as? JsonPrimitive)?.contentOrNull.orEmpty()) {
                        rule(key, if (it.isBlank()) JsonNull else it.toIntOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(it))
                    }
                }
                for ((key,label) in listOf("worktreeOnMerge" to tr("Clean on merge","合并时清理"),
                    "worktreeOnDelete" to tr("Clean on delete","删除时清理"), "worktreeUnchanged" to tr("Clean unchanged","清理未更改项"))) {
                    ToolNote(label)
                    SettingsSegmentedSelector(listOf(true to tr("On","开启"), false to tr("Off","关闭")),
                        (rules[key] as? JsonPrimitive)?.booleanOrNull ?: false, { rule(key,JsonPrimitive(it)) })
                }
            }
        }
        HostField.Snooze, HostField.Dictionary -> {
            list.forEachIndexed { index, item ->
                ToolNote(item.toString())
                TextButton(onClick = { update(JsonArray(list.filterIndexed { i, _ -> i != index }).toString()) }) {
                    Text(tr("Remove from draft","从草稿移除"))
                }
            }
            var first by remember { mutableStateOf("") }
            var aliases by remember { mutableStateOf("") }
            val word = field == HostField.Dictionary
            ToolField(if (word) tr("Term","词条") else tr("Minutes","分钟"), first) { first = it }
            if (word) ToolField(tr("Aliases separated by commas","别名（逗号分隔）"), aliases) { aliases = it }
            TextButton(enabled = if (word) first.isNotBlank() && list.size < 100 else first.toIntOrNull() in 1..43200 && list.size < 8,
                onClick = {
                    val entry = buildJsonObject {
                        if (word) {
                            put("term", first.trim())
                            put("aliases", JsonArray(aliases.split(',', '，').map(String::trim).filter(String::isNotBlank).map(::JsonPrimitive)))
                        } else { put("kind","after"); put("minutes",first.toInt()) }
                    }
                    update(JsonArray(list + entry).toString())
                    first = ""; aliases = ""
                }) { Text(tr("Add to draft","添加到草稿")) }
        }
        else -> Unit
    }
}
