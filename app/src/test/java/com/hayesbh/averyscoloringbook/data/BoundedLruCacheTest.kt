package com.hayesbh.averyscoloringbook.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class BoundedLruCacheTest {
    @Test
    fun retainsOnlyEightMostRecentlyUsedDefinitionsFromCapacityCatalog() {
        val cache = BoundedLruCache<Int, Any>(maximumSize = 8)
        val definitions = List(250) { Any() }

        definitions.forEachIndexed(cache::put)

        assertEquals(8, cache.size())
        assertNull(cache[0])
        assertSame(definitions.last(), cache[249])
    }

    @Test
    fun readRefreshesLeastRecentlyUsedOrder() {
        val cache = BoundedLruCache<Int, String>(maximumSize = 2)
        cache.put(1, "one")
        cache.put(2, "two")

        assertEquals("one", cache[1])
        cache.put(3, "three")

        assertEquals("one", cache[1])
        assertNull(cache[2])
        assertEquals("three", cache[3])
    }
}
