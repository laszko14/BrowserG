package com.jhaiian.clint.browser.delegates

import com.jhaiian.clint.R
import com.jhaiian.clint.browser.MainActivity
import com.jhaiian.clint.browser.videosearch.FilmGroup
import com.jhaiian.clint.browser.videosearch.FilmGroups
import com.jhaiian.clint.browser.videosearch.FilmTabs
import com.jhaiian.clint.browser.videosearch.FilmTarget
import com.jhaiian.clint.browser.videosearch.FilmsOpened
import com.jhaiian.clint.browser.videosearch.SearchResult
import com.jhaiian.clint.tabs.TabGroup
import com.jhaiian.clint.tabs.TabGroupColor
import com.jhaiian.clint.tabs.TabGroupPrefs

/** Dostęp wyszukiwarki wideo do kart: otwieranie filmów w tle, bez wychodzenia z wyszukiwarki. */
internal fun MainActivity.filmTabs() = FilmTabs(groups = { filmGroups() }, open = { films, target -> openFilmsInBackground(films, target) })

private fun MainActivity.filmGroup(group: TabGroup) =
    FilmGroup(group.id, group.name.ifBlank { getString(R.string.tab_group_untitled) }, group.color)

/** Grupy, do których mogą trafić karty otwierane obok bieżącej: ten sam profil i ten sam tryb (zwykły albo incognito). */
private fun MainActivity.filmGroups(): FilmGroups {
    if (!TabGroupPrefs.isEnabled(prefs)) return FilmGroups(enabled = false)
    val active = tabManager.activeTab
    val current = tabManager.groupOf(active)
    val profile = active?.profileId ?: tabManager.activeProfileId
    val others = tabManager.groups.filter { g ->
        g.id != current?.id && g.isIncognito == (active?.isIncognito == true) && tabManager.groupProfile(g.id) == profile
    }
    return FilmGroups(true, current?.let { filmGroup(it) }, others.map { filmGroup(it) })
}

private fun MainActivity.openFilmsInBackground(films: List<SearchResult>, target: FilmTarget): FilmsOpened? {
    if (!tabSessionReady || isFinishing || isDestroyed || films.isEmpty()) return null
    // Karty w tle wczytują się dopiero po wejściu, więc tytuł z wyników jest jedynym opisem.
    val tabs = films.map { film -> openNewTabInBackground(film.url).also { if (it.title.isBlank()) it.title = film.title } }
    val ids = tabs.map { it.id }
    // Karta otwarta w tle dziedziczy grupę bieżącej karty; tu trafia tam, gdzie wskazano.
    when (target) {
        FilmTarget.Loose -> if (tabs.any { it.groupId != null }) tabManager.removeFromGroup(ids)
        is FilmTarget.Group -> tabManager.addToGroup(ids, target.id)
        is FilmTarget.NewGroup -> tabManager.createGroup(target.name, TabGroupColor.next(tabManager.groups.map { it.color }), ids)
    }
    onTabGroupsChanged()
    return FilmsOpened(tabs.size, tabManager.groupOf(tabs.first())?.let { filmGroup(it) })
}
