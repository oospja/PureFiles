package com.purefiles.explorer

import com.purefiles.explorer.feature.browser.*
import com.purefiles.explorer.core.model.FileRef
import org.junit.Assert.*
import org.junit.Test

class SearchScopeTest {
    private val root = Location(FileRef.Local("/root"), "root")
    private val folder = Location(FileRef.Local("/root/a"), "a")

    @Test fun rootHasNoScopeSwitch() {
        val search = BrowserState(path = listOf(root), kind = Kind.FILES).beginSearch()
        assertFalse(search.canLimitSearch)
        assertEquals(root, search.searchRoot)
        assertEquals(Kind.ALL, search.kind)
    }

    @Test fun folderDefaultsToGlobalAndCanBeRestricted() {
        val search = BrowserState(path = listOf(root, folder)).beginSearch()
        assertTrue(search.canLimitSearch)
        assertEquals(root, search.searchRoot)
        val restricted = search.copy(folderOnly = true, kind = Kind.FOLDERS)
        assertEquals(folder, restricted.searchRoot)
        val closed = restricted.endSearch()
        assertEquals(folder, closed.searchRoot)
        assertEquals(Kind.ALL, closed.kind)
        assertEquals(root, closed.beginSearch().searchRoot)
    }
}
