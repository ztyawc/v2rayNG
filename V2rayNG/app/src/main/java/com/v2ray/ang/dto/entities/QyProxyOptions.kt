package com.v2ray.ang.dto.entities

/** QyProxy negotiation fields, owned by the profile and retained by backup/export. */
data class QyProxyOptions(
    val role: String = "cn2",
    val sn: String = "",
    val gameId: Long = 0,
    val serverId: Long = 0,
    val clientType: Long = 20,
    val gameArea: String = "default",
    val zone: String = "",
    val product: String = "hy-android",
    val version: String = "1.0.0",
    val tcpFragment: QyProxyFragmentOptions? = null
)

/** Per-node TCP send shaping; absent in preceding backups and disabled by default. */
data class QyProxyFragmentOptions(
    val enabled: Boolean = false,
    val packets: String = "1-3",
    val length: String = "50-100",
    val interval: String = "10-20",
    val maxSplit: String = "10"
)
