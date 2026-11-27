package com.codex.juris.share

enum class ShareTheme(
    val label: String,
    val top: Int,
    val bottom: Int,
    val accent: Int
) {
    OBSIDIAN("Obsidian", 0xFF1E2538.toInt(), 0xFF0D0E14.toInt(), 0xFFC29B62.toInt()),
    MIDNIGHT("Midnight", 0xFF16202E.toInt(), 0xFF0B1018.toInt(), 0xFF4F6B8F.toInt()),
    VELVET("Velvet", 0xFF241B26.toInt(), 0xFF120E16.toInt(), 0xFF9E7A88.toInt()),
    GOLDEN("Golden", 0xFF2A2118.toInt(), 0xFF14100B.toInt(), 0xFFC9A227.toInt())
}

enum class ShareFormat(val label: String) {
    STORY("Story 9:16"),
    POST("Post 1:1"),
    ABNT("Texto ABNT")
}
