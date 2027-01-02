package com.jhaiian.clint.browser.videosearch

/** Ruchomy podgląd filmu, tak jak podaje go kafelek strony (`previewOf` w video_search_extract.js). Bez zależności od Androida. */
internal sealed interface ThumbPreview {
    /** Krótki film; adres bez rozszerzenia też tu trafia, a prawda wychodzi po pobraniu. */
    data class Video(val url: String) : ThumbPreview
    data class Animation(val url: String) : ThumbPreview
    data class Frames(val urls: List<String>) : ThumbPreview

    companion object {
        private val ANIMATION = Regex("\\.(gif|webp)([?#].*)?$", RegexOption.IGNORE_CASE)

        fun of(text: String): ThumbPreview? {
            val urls = text.split('\n').filter { it.startsWith("http://") || it.startsWith("https://") }
            return when {
                urls.isEmpty() -> null
                urls.size > 1 -> Frames(urls)
                ANIMATION.containsMatchIn(urls[0]) -> Animation(urls[0])
                else -> Video(urls[0])
            }
        }

        /** Ile filmów strony [site] ma podgląd i jakiego rodzaju, do logu (bez adresów). */
        fun summary(site: String, previews: List<String>): String {
            val kinds = previews.map { of(it) }
            return "previews $site: video=${kinds.count { it is Video }} animation=${kinds.count { it is Animation }} frames=${kinds.count { it is Frames }} none=${kinds.count { it == null }}"
        }
    }
}
