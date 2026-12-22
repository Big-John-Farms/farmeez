package com.farmos.mobile.utils

private val THAI_TITLES = listOf("นางสาว", "นาย", "นาง", "คุณ")
private val ENGLISH_TITLES = setOf("khun", "nai", "nang")

/**
 * Name to show on screens (worker list, task cards, pickers, history rows):
 * the nickname when set, otherwise the first whitespace-separated token of the
 * full name with a leading title (Khun/Nai/Nang/Nang Sao/คุณ/นาย/นาง/นางสาว)
 * stripped. The full name stays stored and is what records and exports use.
 */
fun personDisplayName(fullName: String, nickname: String? = null): String {
    val nick = nickname?.trim().orEmpty()
    if (nick.isNotEmpty()) return nick
    val tokens = fullName.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return ""
    var index = 0
    // Thai titles attach to the name without a space, e.g. "นายสมชาย" or "นางสาวมาลี".
    if (tokens[0].any { it.code > 0x7F }) {
        val title = THAI_TITLES.firstOrNull { tokens[0].startsWith(it) }
        if (title != null) {
            val rest = tokens[0].removePrefix(title).trim()
            if (rest.isNotEmpty()) return rest
            index = 1
        }
    }
    while (index < tokens.size) {
        val word = tokens[index].trimEnd('.', ',')
        val lower = word.lowercase()
        if (lower == "nang" && index + 1 < tokens.size &&
            tokens[index + 1].trimEnd('.', ',').lowercase() == "sao"
        ) {
            index += 2
            continue
        }
        if (lower in ENGLISH_TITLES) {
            index += 1
            continue
        }
        break
    }
    return tokens.getOrNull(index) ?: tokens.first()
}
