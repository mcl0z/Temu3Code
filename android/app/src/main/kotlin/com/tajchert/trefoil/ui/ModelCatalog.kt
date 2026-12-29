package com.tajchert.trefoil.ui

import com.tajchert.trefoil.core.model.ModelKey
import com.tajchert.trefoil.core.model.ModelOption
import com.tajchert.trefoil.core.model.ModelPreferences
import com.tajchert.trefoil.core.model.ProviderInstance
import java.util.Locale

// ---------- Model catalog presentation (pure, unit-tested) ----------

/** The backend a multiplexing provider (for example Pi) reports for this model. */
internal val ModelOption.pickerSource: String?
    get() = subProvider?.trim()?.takeIf { it.isNotEmpty() }

/** Keep otherwise identical model and star actions distinguishable for screen readers. */
internal fun ModelOption.pickerLabel(title: String = label): String =
    pickerSource?.let { "$title · $it" } ?: title

/** Versions of one model line, newest first (non-legacy before legacy); [latest] is the first. Size 1 is a plain model. */
internal data class ModelFamily(val key: String, val name: String, val latest: ModelOption, val versions: List<ModelOption>)

internal data class ProviderSection(val instanceId: String, val driver: String, val title: String, val families: List<ModelFamily>)

internal data class ModelCatalog(val favorites: List<ModelOption>, val sections: List<ProviderSection>)

private val separators = Regex("[\\s\\-_()]+")
private val numeric = Regex("^\\d+(\\.\\d+)*$")
private val whitespaceSplit = Regex("\\s+")
private val driverRank = mapOf("claudeAgent" to 0, "codex" to 1, "antigravity" to 2, "cursor" to 3)
/** The retired Grok ACP driver (T3 replaced it with `cursor`, now "Grok Build"): listed after every other agent. */
private const val LEGACY_GROK_DRIVER = "grok"
private val tierWords = mapOf(
    "claudeAgent" to listOf("fable", "opus", "sonnet", "haiku"),
    "codex" to listOf("sol", "astra", "terra", "luna"),
)

/** [version] components, [versionText] ("6.2"), [key] lowercased remaining tokens, [name] remaining tokens as written. */
private class ParsedName(val version: List<Long>?, val versionText: String?, val key: String, val name: String)

private fun parseName(model: ModelOption): ParsedName {
    val text = model.label.takeIf { it.isNotBlank() && it != model.model } ?: model.model
    val tokens = text.split(separators).filter { it.isNotEmpty() }
    val start = tokens.indexOfFirst { numeric.matches(it) }
    if (start < 0) return ParsedName(null, null, tokens.joinToString(" ") { it.lowercase(Locale.ROOT) }, model.label.ifBlank { model.model })
    var end = start
    while (end < tokens.size && numeric.matches(tokens[end])) end++
    val versionText = tokens.subList(start, end).joinToString(".")
    val rest = tokens.subList(0, start) + tokens.subList(end, tokens.size)
    return ParsedName(
        versionText.split('.').map { it.toLongOrNull() ?: Long.MAX_VALUE }, versionText,
        rest.joinToString(" ") { it.lowercase(Locale.ROOT) }, rest.joinToString(" "),
    )
}

/** Version of [model] as shown on a chip ("6.2", "5.5"), or null when unversioned. */
internal fun versionLabel(model: ModelOption): String? = parseName(model).versionText

/** Brand words the provider mark already says; dropped from the short label when a model name remains. */
private val brandWords = setOf("claude", "anthropic", "gpt", "openai", "gemini", "grok")

/**
 * Compact model name for the composer pill, next to the provider mark: family plus version ("Claude Opus 5.5" -> "Opus 5.5",
 * "GPT-6.2-Sol" -> "Sol 6.2"). A name that is only a brand and a version ("GPT-5.5") stays as written.
 */
internal fun shortModelLabel(model: ModelOption): String {
    val full = model.label.ifBlank { model.model }
    val tokens = full.split(separators).filter { it.isNotEmpty() }
    val kept = tokens.filterNot { it.lowercase(Locale.ROOT) in brandWords }
    if (kept.size == tokens.size || kept.none { !numeric.matches(it) }) return full
    // "6.2 Sol" (the brand stood before the version) reads as "Sol 6.2".
    val leadingVersion = kept.takeWhile { numeric.matches(it) }
    return (kept.drop(leadingVersion.size) + leadingVersion).joinToString(" ")
}

private val claudeSlug = Regex("claude-([a-z]+)-(\\d+)(?:-(\\d{1,2}))?(?:-\\d{8})?")
private val gptSlug = Regex("gpt-(\\d+(?:\\.\\d+)*)((?:-[a-z]+)*)")
private val geminiSlug = Regex("gemini-(\\d+(?:\\.\\d+)*)((?:-[a-z]+)+)")

private fun titleWords(dashed: String): String =
    dashed.split('-').filter { it.isNotEmpty() }.joinToString("") { word ->
        " " + word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    }

/** A readable name for a slug the catalog does not list; an unrecognised slug stays as it is. */
private fun modelNameFromSlug(slug: String): String {
    claudeSlug.matchEntire(slug)?.destructured?.let { (family, major, minor) ->
        return titleWords(family).trim() + " " + if (minor.isEmpty()) major else "$major.$minor"
    }
    gptSlug.matchEntire(slug)?.destructured?.let { (version, words) -> return "GPT-$version${titleWords(words)}" }
    geminiSlug.matchEntire(slug)?.destructured?.let { (version, words) -> return "Gemini $version${titleWords(words)}" }
    return slug
}

/** The catalog entry for [slug] on the first of [instanceIds] that lists it. */
internal fun catalogEntry(slug: String, instanceIds: List<String>, models: List<ModelOption>): ModelOption? =
    instanceIds.firstNotNullOfOrNull { id -> models.firstOrNull { it.instanceId == id && it.model == slug } }

/** [shortModelLabel] of the catalog entry for [slug], else a name read from the slug itself. */
internal fun shortModelName(slug: String, instanceIds: List<String>, models: List<ModelOption>): String =
    catalogEntry(slug, instanceIds, models)?.let(::shortModelLabel) ?: modelNameFromSlug(slug)

/** Component-wise numeric comparison; missing components count as 0. */
private fun compareVersions(a: List<Long>, b: List<Long>): Int {
    for (i in 0 until maxOf(a.size, b.size)) {
        val c = (a.getOrNull(i) ?: 0L).compareTo(b.getOrNull(i) ?: 0L)
        if (c != 0) return c
    }
    return 0
}

private class ParsedModel(val option: ModelOption, val parsed: ParsedName, val searchBlob: String)

private class CatalogBuildCacheEntry(
    val models: List<ModelOption>,
    val providers: List<ProviderInstance>,
    val prefs: ModelPreferences,
    val current: ModelOption?,
    val catalog: ModelCatalog,
    val searchBlobs: Map<ModelKey, String>,
)

@Volatile
private var lastCatalogBuild: CatalogBuildCacheEntry? = null

@Volatile
private var lastSearchBlobsByCatalog: Pair<ModelCatalog, Map<ModelKey, String>>? = null

private fun buildSearchBlob(option: ModelOption, parsed: ParsedName, header: String): String =
    buildString(option.label.length + option.model.length + header.length + parsed.name.length + 16) {
        append(option.label.lowercase(Locale.ROOT))
        append('\n')
        append(option.model.lowercase(Locale.ROOT))
        option.pickerSource?.let {
            append('\n')
            append(it.lowercase(Locale.ROOT))
        }
        option.shortName?.let {
            append('\n')
            append(it.lowercase(Locale.ROOT))
        }
        append('\n')
        append(parsed.name.lowercase(Locale.ROOT))
        append('\n')
        append(header.lowercase(Locale.ROOT))
    }

private val newestFirst = compareBy<ParsedModel> { it.option.isLegacy }.then { a, b ->
    val va = a.parsed.version
    val vb = b.parsed.version
    if (va != null && vb != null) compareVersions(vb, va) else 0
}

private fun sectionFamilies(
    driver: String,
    instanceId: String,
    header: String,
    models: List<ModelOption>,
    prefs: ModelPreferences,
    searchBlobsOut: MutableMap<ModelKey, String>,
): List<ModelFamily> {
    // LinkedHashMap keeps first appearance; only versioned models share a family, unversioned ones stand alone by slug.
    val groups = LinkedHashMap<String, MutableList<ParsedModel>>()
    models.forEach { m ->
        val parsed = parseName(m)
        val blob = buildSearchBlob(m, parsed, header)
        searchBlobsOut[ModelKey.of(m)] = blob
        // A version chip must never switch backends. Keep the existing keys for unsourced models.
        val source = m.pickerSource
        val groupKey = when {
            parsed.version == null -> "u:${m.model}"
            source != null -> "s:${source.length}:$source:${parsed.key}"
            else -> "v:${parsed.key}"
        }
        groups.getOrPut(groupKey) { mutableListOf() }.add(ParsedModel(m, parsed, blob))
    }
    val order = prefs.modelOrder[instanceId].orEmpty()
    val orderIndex = if (order.isNotEmpty()) {
        buildMap(order.size) {
            order.forEachIndexed { index, slug -> if (slug !in this) put(slug, index) }
        }
    } else {
        emptyMap()
    }
    val tiers = tierWords[driver]
    val unranked = Int.MAX_VALUE
    val rankedFamilies = groups.entries.map { (groupKey, members) ->
        val sorted = members.sortedWith(newestFirst)
        val latest = sorted.first()
        val versions = sorted.map { it.option }
        // Preserve the full v:/u: groupKey so versioned and unversioned families sharing a name never collide.
        val family = ModelFamily(
            groupKey,
            latest.parsed.name,
            latest.option,
            versions,
        )
        val rank = when {
            orderIndex.isNotEmpty() -> versions.minOfOrNull { v -> orderIndex[v.model] ?: unranked } ?: unranked
            tiers != null -> latest.parsed.key.split(' ').mapNotNull { t -> tiers.indexOf(t).takeIf { it >= 0 } }.minOrNull() ?: unranked
            else -> 0
        }
        Triple(family, rank, versions.all { it.isLegacy })
    }
    // sortedWith is stable, so equal ranks keep first appearance in the catalog.
    return rankedFamilies
        .sortedWith(compareBy<Triple<ModelFamily, Int, Boolean>>({ it.second }, { it.third }))
        .map { it.first }
}

internal fun buildModelCatalog(models: List<ModelOption>, providers: List<ProviderInstance>, prefs: ModelPreferences, current: ModelOption?): ModelCatalog {
    lastCatalogBuild?.let { cached ->
        if (cached.models == models && cached.providers == providers && cached.prefs == prefs && cached.current == current) {
            return cached.catalog
        }
    }
    val visible = models.filter { m -> m.sameModelAs(current) || m.model !in prefs.hiddenModels[m.instanceId].orEmpty() }
    val searchBlobs = HashMap<ModelKey, String>(visible.size.coerceAtLeast(4) * 2)
    val headerById = HashMap<String, String>(providers.size.coerceAtLeast(4) * 2)
    for (p in providers) {
        if (p.instanceId !in headerById) {
            headerById[p.instanceId] = instanceHeader(p.instanceId, providers)
        }
    }
    val sections = visible.groupBy { it.instanceId }.map { (instanceId, members) ->
        val driver = providers.firstOrNull { it.instanceId == instanceId }?.driver ?: instanceId
        val header = headerById.getOrPut(instanceId) { instanceHeader(instanceId, providers) }
        ProviderSection(instanceId, driver, header, sectionFamilies(driver, instanceId, header, members, prefs, searchBlobs))
    }.sortedBy { if (it.driver == LEGACY_GROK_DRIVER) 6 else driverRank[it.driver] ?: 4 }
    val favorites = prefs.favorites.distinct().mapNotNull { key ->
        models.firstOrNull { ModelKey.of(it) == key }?.also { fav ->
            if (key !in searchBlobs) {
                val header = headerById.getOrPut(fav.instanceId) { instanceHeader(fav.instanceId, providers) }
                searchBlobs[key] = buildSearchBlob(fav, parseName(fav), header)
            }
        }
    }
    val catalog = ModelCatalog(favorites, sections)
    lastCatalogBuild = CatalogBuildCacheEntry(models, providers, prefs, current, catalog, searchBlobs)
    lastSearchBlobsByCatalog = catalog to searchBlobs
    return catalog
}

/**
 * Models matching every whitespace token of [query] (case-insensitive substring of label, slug, short name, family name or
 * provider or backend name): favourites first, then catalog order (sections, families, newest version first). Empty query gives none.
 */
@JvmOverloads
internal fun searchModels(
    models: List<ModelOption>,
    providers: List<ProviderInstance>,
    prefs: ModelPreferences,
    query: String,
    precomputedCatalog: ModelCatalog? = null,
): List<ModelOption> {
    val tokens = query.lowercase(Locale.ROOT).split(whitespaceSplit).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return emptyList()
    val catalog = precomputedCatalog ?: buildModelCatalog(models, providers, prefs, null)
    val cachedBlobs = lastSearchBlobsByCatalog?.takeIf { it.first === catalog }?.second
    val headerById = if (cachedBlobs != null) null else HashMap<String, String>(providers.size.coerceAtLeast(4) * 2).also { map ->
        for (p in providers) {
            if (p.instanceId !in map) {
                map[p.instanceId] = instanceHeader(p.instanceId, providers)
            }
        }
    }
    val ordered = catalog.favorites + catalog.sections.flatMap { s -> s.families.flatMap { it.versions } }
    return ordered.distinctBy { ModelKey.of(it) }.filter { m ->
        val blob = cachedBlobs?.get(ModelKey.of(m)) ?: run {
            val header = headerById!!.getOrPut(m.instanceId) { instanceHeader(m.instanceId, providers) }
            buildSearchBlob(m, parseName(m), header)
        }
        tokens.all { t -> t in blob }
    }
}

/** The family containing [model] in [catalog]; null when [model] is null or not listed (e.g. a hidden favourite). */
internal fun familyOf(catalog: ModelCatalog, model: ModelOption?): ModelFamily? =
    model?.let { m -> catalog.sections.firstNotNullOfOrNull { s -> s.families.firstOrNull { f -> f.versions.any { it.sameModelAs(m) } } } }
