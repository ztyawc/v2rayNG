package com.v2ray.ang.ui.main

import java.util.UUID

/** Main-thread request ownership; a late reply must not complete a newer test. */
internal class MainTestRequests {
    data class Bulk(val id: String, val groupId: String)

    private var current: String? = null
    private var awaitingEndpoint: String? = null
    var bulk: Bulk? = null
        private set
    val isTesting: Boolean get() = current != null || bulk != null

    fun beginCurrent(): String = UUID.randomUUID().toString().also {
        awaitingEndpoint = null
        current = it
    }

    // The daemon reports latency first, then optionally the exit IP for the same request.
    fun acceptResult(id: String, hasEndpoint: Boolean, successful: Boolean): Boolean {
        if (completeCurrent(id)) {
            awaitingEndpoint = if (successful && !hasEndpoint) id else null
            return true
        }
        if (!hasEndpoint || !successful || id != awaitingEndpoint) return false
        awaitingEndpoint = null
        return true
    }

    fun completeCurrent(id: String): Boolean {
        if (id != current) return false
        current = null
        return true
    }

    fun invalidateCurrent() {
        awaitingEndpoint = null
        current = null
    }

    fun beginBulk(groupId: String): Bulk = Bulk(UUID.randomUUID().toString(), groupId).also { bulk = it }

    fun completeBulk(id: String): Bulk? {
        val request = bulk?.takeIf { it.id == id } ?: return null
        bulk = null
        return request
    }

    fun cancelBulk() {
        bulk = null
    }
}
