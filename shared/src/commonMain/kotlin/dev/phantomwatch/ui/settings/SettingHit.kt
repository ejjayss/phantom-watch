package dev.phantomwatch.ui.settings

data class SettingHit(
    val category: SettingCategory,
    val categoryIndex: Int,
    val item: SettingItem,
)

// key names carry the words users type, subtitle size finds subs_size without resolving locales
fun settingsHits(
    categories: List<SettingCategory>,
    query: String,
    labels: Map<String, String> = emptyMap(),
): List<SettingHit> {
    val terms = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (terms.isEmpty()) return emptyList()
    return categories.flatMapIndexed { index, category ->
        category.items.mapNotNull { item ->
            val hay = haystack(category, item, labels)
            if (terms.all { hay.contains(it) }) SettingHit(category, index, item) else null
        }
    }
}

private fun haystack(category: SettingCategory, item: SettingItem, labels: Map<String, String>): String {
    val words = mutableListOf(category.id, labels[category.title.key].orEmpty())
    words += labels[item.title.key].orEmpty()
    item.note?.let { words += labels[it.key].orEmpty() }
    when (item) {
        is SettingItem.Toggle -> words += item.key
        is SettingItem.Choice -> words += item.key
        is SettingItem.Action -> words += item.action.name.splitCamel()
        is SettingItem.Value -> Unit
    }
    return words.joinToString(" ").lowercase().replace('_', ' ')
}

private fun String.splitCamel(): String =
    replace(Regex("([a-z0-9])([A-Z])"), "$1 $2")
