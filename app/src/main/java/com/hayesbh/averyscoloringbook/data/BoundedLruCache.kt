package com.hayesbh.averyscoloringbook.data

internal class BoundedLruCache<K, V>(
    private val maximumSize: Int,
) {
    init {
        require(maximumSize > 0)
    }

    private val values = object : LinkedHashMap<K, V>(
        maximumSize,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<K, V>,
        ): Boolean = size > maximumSize
    }

    @Synchronized
    operator fun get(key: K): V? = values[key]

    @Synchronized
    fun put(key: K, value: V) {
        values[key] = value
    }

    @Synchronized
    fun size(): Int = values.size
}
