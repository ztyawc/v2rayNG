package com.v2ray.ang.fmt

import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.QyProxyOptions
import com.v2ray.ang.dto.entities.QyProxyFragmentOptions
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.idnHost
import com.v2ray.ang.util.Utils
import java.net.URI

/** Primary, CN2 and CN2 download share QyProxy framing, with separate role sessions. */
object QyProxyFmt : FmtBase() {
    const val PRIMARY = "primary"
    const val CN2 = "cn2"
    const val CN2_DOWNLOAD = "cn2_download"
    private val fragmentKeys = setOf("fragment", "fragment-packets", "fragment-length", "fragment-interval", "fragment-max-split")
    private val keys = setOf("role", "sn", "game-id", "server-id", "client-type", "game-area", "zone", "product", "version") + fragmentKeys

    fun supportsFragment(role: String): Boolean = role == CN2 || role == CN2_DOWNLOAD

    fun isValidFragment(fragment: QyProxyFragmentOptions): Boolean {
        if (!fragment.enabled) return true
        return fragment.packets in (1..8).map { "1-$it" } &&
            validRange(fragment.length, 1, 4096) && validRange(fragment.interval, 0, 1000) &&
            fragment.maxSplit.length in 1..2 && fragment.maxSplit.all { it in '0'..'9' } &&
            fragment.maxSplit.toIntOrNull() in 1..32
    }

    private fun validRange(value: String, minimum: Int, maximum: Int): Boolean {
        if (value.length !in 1..11) return false
        val parts = value.split('-')
        if (parts.size !in 1..2 || parts.any { it.isEmpty() || it.any { c -> c !in '0'..'9' } }) return false
        val from = parts[0].toIntOrNull() ?: return false
        val to = parts.last().toIntOrNull() ?: return false
        return from in minimum..maximum && to in from..maximum
    }

    fun isValid(config: ProfileItem): Boolean {
        val options = config.qyProxy ?: return false
        val port = config.serverPort?.toIntOrNull() ?: return false
        val host = config.server.orEmpty()
        if (host.isBlank() || ':' in host || host.any { it.isWhitespace() || it == '\u0000' } || port !in 1..65535) return false
        if (options.role != PRIMARY && options.role != CN2 && options.role != CN2_DOWNLOAD) return false
        options.tcpFragment?.let { fragment ->
            if (fragment.enabled && !supportsFragment(options.role) || !isValidFragment(fragment)) return false
        }
        if (listOf(options.gameId, options.serverId, options.clientType).any { it !in 1..0xffffffffL }) return false
        val username = config.username.orEmpty()
        val texts = listOf(username, config.password.orEmpty(), options.sn, options.gameArea, options.product, options.version)
        if (texts.any { it.isBlank() || it.toByteArray(Charsets.UTF_8).size !in 1..128 || '\u0000' in it }) return false
        if (options.zone.toByteArray(Charsets.UTF_8).size > 128 || '\u0000' in options.zone) return false
        return '&' !in username && '&' !in options.sn &&
                "$username&${options.clientType}&${options.gameId}&${options.sn}".toByteArray(Charsets.UTF_8).size <= 254
    }

    fun parse(text: String): ProfileItem? {
        return try {
            val uri = URI(Utils.fixIllegalUrl(text))
            if (!uri.scheme.equals("qyproxy", true) || uri.rawPath.orEmpty().isNotEmpty()) null
            else {
                val credentials = uri.rawUserInfo?.split(':', limit = 2)?.map(Utils::decodeURIComponent)
                val query = linkedMapOf<String, String>()
                for (item in uri.rawQuery.orEmpty().split('&')) {
                    val pair = item.split('=', limit = 2)
                    if (pair.size != 2) return null
                    val key = Utils.decodeURIComponent(pair[0])
                    if (key !in keys || query.containsKey(key)) return null
                    query[key] = Utils.decodeURIComponent(pair[1])
                }
                val fragment = if (fragmentKeys.any(query::containsKey)) {
                    val enabled = when (query["fragment"]) { "1" -> true; "0" -> false; else -> return null }
                    QyProxyFragmentOptions(enabled, query["fragment-packets"] ?: "1-3",
                        query["fragment-length"] ?: "50-100", query["fragment-interval"] ?: "10-20",
                        query["fragment-max-split"] ?: "10")
                } else null
                if (credentials?.size != 2) null
                else ProfileItem.create(EConfigType.QYPROXY).apply {
                    remarks = Utils.decodeURIComponent(uri.rawFragment.orEmpty()).ifEmpty { "none" }
                    server = uri.idnHost
                    serverPort = uri.port.toString()
                    username = credentials[0]
                    password = credentials[1]
                    qyProxy = QyProxyOptions(
                        role = query["role"] ?: CN2,
                        sn = query["sn"].orEmpty(),
                        gameId = query["game-id"]?.toLongOrNull() ?: 0,
                        serverId = query["server-id"]?.toLongOrNull() ?: 0,
                        clientType = query["client-type"]?.let { it.toLongOrNull() ?: return null } ?: 20,
                        gameArea = query["game-area"] ?: "default",
                        zone = query["zone"].orEmpty(),
                        product = query["product"] ?: "hy-android",
                        version = query["version"] ?: "1.0.0",
                        tcpFragment = fragment
                    )
                }.takeIf(::isValid)
            }
        } catch (_: Exception) {
            // Import failures must not log the URI, which contains the secret.
            null
        }
    }

    fun toUri(config: ProfileItem): String {
        require(isValid(config)) { "Invalid QyProxy profile" }
        val options = requireNotNull(config.qyProxy)
        val query = hashMapOf(
            "role" to options.role, "sn" to options.sn,
            "game-id" to options.gameId.toString(), "server-id" to options.serverId.toString(),
            "client-type" to options.clientType.toString(), "game-area" to options.gameArea,
            "zone" to options.zone, "product" to options.product, "version" to options.version
        )
        options.tcpFragment?.let { fragment ->
            query.putAll(mapOf("fragment" to if (fragment.enabled) "1" else "0",
                "fragment-packets" to fragment.packets, "fragment-length" to fragment.length,
                "fragment-interval" to fragment.interval, "fragment-max-split" to fragment.maxSplit))
        }
        return toUriWithEncodedUserInfo(config,
            "${Utils.encodeURIComponent(config.username.orEmpty())}:${Utils.encodeURIComponent(config.password.orEmpty())}", query)
    }
}
