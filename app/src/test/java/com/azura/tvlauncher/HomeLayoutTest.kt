package com.azura.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeLayoutTest {
    private fun app(p: String) = Entry.App(p)
    private fun group(id: String, vararg apps: String) = Entry.Group(Folder(id, id.uppercase(), apps.toList()))
    private fun show(entries: List<Entry>) = entries.joinToString(" ") { e ->
        when (e) { is Entry.App -> e.pkg; is Entry.Group -> "${e.folder.id}[${e.folder.apps.joinToString(",")}]" }
    }
    private val all: (Entry) -> Boolean = { true }

    @Test
    fun syncKeepsTheOrderDropsRemovedAppsAndPutsNewOnesLast() {
        val saved = listOf(app("c"), group("f1", "x", "gone"), app("gone2"), app("a"))
        assertEquals("c f1[x] a b d", show(HomeLayout.sync(saved, listOf("a", "b", "c", "d", "x"))))
    }

    @Test
    fun syncDropsAFolderLeftEmptyAndAnAppListedTwice() {
        val saved = listOf(group("f1", "gone"), app("a"), group("f2", "a", "b"))
        assertEquals("a f2[b]", show(HomeLayout.sync(saved, listOf("a", "b"))))
    }

    @Test
    fun oldPinsBecomeTheFrontOfTheOrder() {
        val seed = listOf("n", "y").map { app(it) }   // pinned, by name
        assertEquals("n y a b", show(HomeLayout.sync(seed, listOf("a", "b", "n", "y"))))
    }

    @Test
    fun moveForwardAndBack() {
        val e = listOf(app("a"), app("b"), app("c"), app("d"))
        assertEquals("b c a d", show(HomeLayout.move(e, all, 0, 2)))
        assertEquals("a d b c", show(HomeLayout.move(e, all, 3, 1)))
        assertEquals("a b c d", show(HomeLayout.move(e, all, 1, 1)))
        assertEquals("a b c d", show(HomeLayout.move(e, all, 1, 9)))
    }

    @Test
    fun moveCountsOnlyWhatIsShownAndKeepsHiddenAppsInPlace() {
        val e = listOf(app("a"), app("hidden"), app("b"), app("c"))
        val shown: (Entry) -> Boolean = { it != app("hidden") }
        // On screen: a b c. Moving c to the front.
        assertEquals("c a hidden b", show(HomeLayout.move(e, shown, 2, 0)))
        // Moving a to the end.
        assertEquals("hidden b c a", show(HomeLayout.move(e, shown, 0, 2)))
    }

    @Test
    fun foldersAreMadeFilledEmptiedAndDissolved() {
        var e: List<Entry> = listOf(app("a"), app("b"), app("c"))
        e = HomeLayout.newFolder(e, "b", "f1", "Kids")
        assertEquals("a f1[b] c", show(e))
        e = HomeLayout.addToFolder(e, "c", "f1")
        assertEquals("a f1[b,c]", show(e))
        e = HomeLayout.removeFromFolder(e, "b")
        assertEquals("a f1[c] b", show(e))
        e = HomeLayout.removeFromFolder(e, "c")   // the last one: the folder goes
        assertEquals("a c b", show(e))
        e = HomeLayout.newFolder(e, "a", HomeLayout.newId(e), "X")
        e = HomeLayout.addToFolder(e, "b", "f1")
        assertEquals("c f1[a,b]", show(HomeLayout.toFront(e, e[1])))
        assertEquals("a b c", show(HomeLayout.dissolve(e, "f1")))
    }

    @Test
    fun movingAnAppBetweenFoldersEmptiesTheOldOne() {
        val e = listOf(group("f1", "a"), group("f2", "b"))
        assertEquals("f2[b,a]", show(HomeLayout.addToFolder(e, "a", "f2")))
        assertEquals("f1[a] f2[b]", show(HomeLayout.addToFolder(e, "a", "nope")))
    }

    @Test
    fun jsonRoundTripAndBadInput() {
        val e = listOf(app("a"), Entry.Group(Folder("f1", "Kids & \"co\"", listOf("b", "c"))))
        assertEquals(e, HomeLayout.parse(HomeLayout.toJson(e)))
        assertEquals(emptyList<Entry>(), HomeLayout.parse("not json"))
        assertEquals(emptyList<Entry>(), HomeLayout.parse(""))
        assertEquals("f2", HomeLayout.newId(listOf(group("f1", "a"))))
    }
}
