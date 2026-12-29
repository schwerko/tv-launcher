package com.azura.tvlauncher

import org.json.JSONArray
import org.json.JSONObject

/** A named group of apps that shows as one tile on the home grid. */
data class Folder(val id: String, val name: String, val apps: List<String>)

/** One place in the home grid's order: an app, or a folder of apps. */
sealed class Entry {
    data class App(val pkg: String) : Entry()
    data class Group(val folder: Folder) : Entry()
}

/**
 * The order of the home grid and its folders. Pure list logic, kept apart from Android so it can
 * be tested: every function returns a new list and leaves its input alone.
 */
object HomeLayout {

    fun parse(json: String): List<Entry> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).mapNotNull { i ->
            when (val item = a.get(i)) {
                is String -> Entry.App(item)
                is JSONObject -> {
                    val apps = item.optJSONArray("apps") ?: JSONArray()
                    Entry.Group(Folder(item.getString("id"), item.optString("name"),
                        (0 until apps.length()).map { apps.getString(it) }))
                }
                else -> null
            }
        }
    }.getOrDefault(emptyList())

    fun toJson(entries: List<Entry>): String = JSONArray().apply {
        for (e in entries) when (e) {
            is Entry.App -> put(e.pkg)
            is Entry.Group -> put(JSONObject().put("id", e.folder.id).put("name", e.folder.name)
                .put("apps", JSONArray(e.folder.apps)))
        }
    }.toString()

    /**
     * Brings a saved order up to date with what is installed: apps that are gone drop out, new
     * ones join at the end in the order given (by name), and a folder left empty disappears.
     * Never call it with an empty [installed] list from a failed or unfinished scan.
     */
    fun sync(saved: List<Entry>, installed: List<String>): List<Entry> {
        val present = installed.toSet()
        val seen = HashSet<String>()
        val kept = saved.mapNotNull { e ->
            when (e) {
                is Entry.App -> e.takeIf { it.pkg in present && seen.add(it.pkg) }
                is Entry.Group -> e.folder.apps.filter { it in present && seen.add(it) }
                    .takeIf { it.isNotEmpty() }?.let { Entry.Group(e.folder.copy(apps = it)) }
            }
        }
        return kept + installed.filter { it !in seen }.map { Entry.App(it) }
    }

    /** Moves the entry at [from] so that it ends up at [to]; both count only the [shown] entries. */
    fun move(entries: List<Entry>, shown: (Entry) -> Boolean, from: Int, to: Int): List<Entry> {
        val visible = entries.filter(shown)
        if (from !in visible.indices || to !in visible.indices || from == to) return entries
        val moving = visible[from]
        val anchor = visible[to]
        val rest = entries.filter { it !== moving }
        val at = rest.indexOfFirst { it === anchor } + if (to > from) 1 else 0
        return rest.subList(0, at) + moving + rest.subList(at, rest.size)
    }

    fun toFront(entries: List<Entry>, entry: Entry): List<Entry> =
        if (entry !in entries) entries else listOf(entry) + (entries - entry)

    /** Takes [pkg] from wherever it is and puts it at the end of the folder [folderId]. */
    fun addToFolder(entries: List<Entry>, pkg: String, folderId: String): List<Entry> {
        if (entries.none { it is Entry.Group && it.folder.id == folderId }) return entries
        return without(entries, pkg).map { e ->
            if (e is Entry.Group && e.folder.id == folderId) Entry.Group(e.folder.copy(apps = e.folder.apps + pkg)) else e
        }
    }

    /** Turns the tile of [pkg] into a new folder that holds it, in the same place. */
    fun newFolder(entries: List<Entry>, pkg: String, id: String, name: String): List<Entry> {
        val folder = Entry.Group(Folder(id, name, listOf(pkg)))
        val at = entries.indexOfFirst { it is Entry.App && it.pkg == pkg }
        if (at >= 0) return entries.toMutableList().also { it[at] = folder }
        return without(entries, pkg) + folder
    }

    /** Puts [pkg] back on the grid, right after the folder it was in. */
    fun removeFromFolder(entries: List<Entry>, pkg: String): List<Entry> {
        val at = entries.indexOfFirst { it is Entry.Group && pkg in it.folder.apps }
        if (at < 0) return entries
        val out = without(entries, pkg).toMutableList()
        // The folder may have vanished with its last app.
        val after = if (out.getOrNull(at) is Entry.Group && (out[at] as Entry.Group).folder.id == (entries[at] as Entry.Group).folder.id) at + 1 else at
        out.add(after, Entry.App(pkg))
        return out
    }

    fun rename(entries: List<Entry>, folderId: String, name: String): List<Entry> = entries.map { e ->
        if (e is Entry.Group && e.folder.id == folderId) Entry.Group(e.folder.copy(name = name)) else e
    }

    /** Removes the folder; its apps take its place on the grid. */
    fun dissolve(entries: List<Entry>, folderId: String): List<Entry> = entries.flatMap { e ->
        if (e is Entry.Group && e.folder.id == folderId) e.folder.apps.map { Entry.App(it) } else listOf(e)
    }

    fun newId(entries: List<Entry>): String {
        val used = entries.filterIsInstance<Entry.Group>().map { it.folder.id }.toSet()
        return generateSequence(1) { it + 1 }.map { "f$it" }.first { it !in used }
    }

    /** Without [pkg] anywhere; a folder that loses its last app goes too. */
    private fun without(entries: List<Entry>, pkg: String): List<Entry> = entries.mapNotNull { e ->
        when (e) {
            is Entry.App -> e.takeIf { it.pkg != pkg }
            is Entry.Group -> if (pkg !in e.folder.apps) e else (e.folder.apps - pkg).takeIf { it.isNotEmpty() }
                ?.let { Entry.Group(e.folder.copy(apps = it)) }
        }
    }
}
