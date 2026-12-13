/**
 * Tubio Music (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.ui.tubio

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import timber.log.Timber

data class Load<T>(val data: T? = null, val error: String? = null, val loading: Boolean = false)

enum class HubTab(val label: String, val title: String, val icon: TubioIcon) {
    HOME("Listen Now", "Listen Now", TubioIcon.Sparkles),
    EXPLORE("Explore", "Explore", TubioIcon.Compass),
    LIBRARY("Library", "Your Library", TubioIcon.Library),
    STATS("Stats", "Listening Stats", TubioIcon.Stats),
}

enum class SearchChip(val label: String) {
    ALL("All"), SONGS("Songs"), ARTISTS("Artists"), ALBUMS("Albums"), VIDEOS("Videos"), PLAYLISTS("Playlists")
}

sealed interface Screen {
    data object Hub : Screen
    data object Player : Screen
    data class Artist(val id: String) : Screen
    data class Album(val id: String) : Screen
    data class Playlist(val id: String) : Screen
    data class AccountPlaylist(val id: String, val title: String) : Screen
    data class LocalPlaylist(val id: String, val title: String) : Screen
    data class MoodPage(val title: String, val browseId: String, val params: String?) : Screen
}

/** One level of the back stack; keeps its own focus memory. */
class Entry(val screen: Screen, val key: Int) {
    val focus = FocusMemory()
}

/** Screen stack, hub selection and cached page data. Lives as long as music mode does. */
class TubioViewModel : ViewModel() {
    val stack = mutableStateListOf(Entry(Screen.Hub, 0))
    private var nextKey = 1

    var tab by mutableStateOf(HubTab.HOME)
    var query by mutableStateOf("")
    var submittedQuery by mutableStateOf<String?>(null)
        private set
    var chip by mutableStateOf(SearchChip.ALL)

    /** Set to open the search field the next time the hub is shown. */
    var editSearch by mutableStateOf(false)

    private val pages = HashMap<String, MutableState<Load<Any>>>()

    val top: Entry get() = stack.last()

    /** Returns the entry that left the stack so its saved scroll state can be dropped. */
    fun pop(): Entry? = if (stack.size > 1) stack.removeAt(stack.lastIndex) else null

    fun push(screen: Screen) {
        if (top.screen == screen) return
        if (screen == Screen.Player) stack.removeAll { it.screen == Screen.Player }
        stack.add(Entry(screen, nextKey++))
    }

    fun showHub() {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    fun selectTab(target: HubTab) {
        showHub()
        submittedQuery = null
        query = ""
        tab = target
    }

    fun submitSearch() {
        val text = query.trim()
        submittedQuery = text.ifEmpty { null }
        chip = SearchChip.ALL
    }

    fun clearSearch() {
        submittedQuery = null
        query = ""
    }

    /**
     * Cached page state. Loads on first use; [refresh] reloads while the old content stays up.
     * A page that failed is tried again the next time it is asked for.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> page(key: String, block: suspend () -> T): State<Load<T>> {
        val state = pages.getOrPut(key) { mutableStateOf(Load()) }
        val current = state.value
        if (current.data == null && !current.loading) fetch(state, block as suspend () -> Any)
        return state as State<Load<T>>
    }

    fun <T : Any> refresh(key: String, block: suspend () -> T) {
        val state = pages[key] ?: return
        if (!state.value.loading) fetch(state, block)
    }

    fun drop(key: String) {
        pages.remove(key)
    }

    private fun fetch(state: MutableState<Load<Any>>, block: suspend () -> Any) {
        state.value = state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            state.value = try {
                Load(data = block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Tubio Music: page failed")
                Load(data = state.value.data, error = e.message ?: "Unable to load YouTube Music.")
            }
        }
    }
}
