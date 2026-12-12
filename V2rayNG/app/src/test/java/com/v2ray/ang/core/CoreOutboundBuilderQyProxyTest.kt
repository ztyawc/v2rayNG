package com.v2ray.ang.core

import com.google.gson.JsonParser
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.QyProxyOptions
import com.v2ray.ang.dto.entities.QyProxyFragmentOptions
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.util.JsonUtil
import org.junit.Assert.*
import org.junit.Test

class CoreOutboundBuilderQyProxyTest {
    private fun profile() = ProfileItem.create(EConfigType.QYPROXY).apply {
        server = "198.51.100.7"
        serverPort = "7025"
        username = "test-user"
        password = "test-secret"
        qyProxy = QyProxyOptions(sn = "test-device", gameId = 456, serverId = 123, gameArea = "hk")
    }

    @Test fun nativeSettingsPreserveRoleCredentialsAndDistinctGameAndServerIds() {
        for (role in listOf("primary", "cn2", "cn2_download")) {
            val p = profile().apply { qyProxy = qyProxy!!.copy(role = role) }
            val out = CoreOutboundBuilder.toOutboundQyProxy(p)!!
            assertEquals("qyproxy", out.protocol)
            assertFalse(out.mux!!.enabled)
            val json = JsonParser.parseString(JsonUtil.toJson(out)).asJsonObject.getAsJsonObject("settings")
            assertEquals("198.51.100.7", json["address"].asString)
            assertEquals(7025, json["port"].asInt)
            assertEquals("test-user", json["user"].asString)
            assertEquals("test-secret", json["password"].asString)
            assertEquals(role, json["role"].asString)
            assertEquals("test-device", json["sn"].asString)
            assertEquals(456, json["gameId"].asInt)
            assertEquals(123, json["serverId"].asInt)
            assertEquals(20, json["clientType"].asInt)
            assertEquals("hk", json["gameArea"].asString)
            assertEquals("hk", json["zone"].asString)
            assertEquals("hy-android", json["product"].asString)
            assertEquals("1.0.0", json["clientVersion"].asString)
            assertFalse(json.has("cmccProtocol"))
        }
    }

    @Test fun invalidNativeSettingsAreRejected() {
        listOf(profile().apply { qyProxy = null }, profile().apply { qyProxy = qyProxy!!.copy(role = "unknown") },
            profile().apply { qyProxy = qyProxy!!.copy(sn = "") }, profile().apply { serverPort = "0" },
            profile().apply { qyProxy = qyProxy!!.copy(serverId = 0x100000000L) })
            .forEach { assertNull(CoreOutboundBuilder.toOutboundQyProxy(it)) }
    }

    @Test fun primaryPreservesPersonalPasswordAndIndependentGameAreaAndZone() {
        val p = profile().apply {
            password = "personal-node-password"
            qyProxy = qyProxy!!.copy(role = "primary", gameArea = "hk", zone = "sg")
        }
        val out = CoreOutboundBuilder.toOutboundQyProxy(p)!!
        assertEquals("primary", out.settings!!.role)
        assertEquals("personal-node-password", out.settings!!.password)
        assertEquals("hk", out.settings!!.gameArea)
        assertEquals("sg", out.settings!!.zone)
        assertFalse(out.mux!!.enabled)
    }

    @Test fun fragmentSettingsAreTcpOnlyAndIndependentOfGlobalTlsFragmentation() {
        for (role in listOf("cn2", "cn2_download")) {
            val p = profile().apply { qyProxy = qyProxy!!.copy(role = role,
                tcpFragment = QyProxyFragmentOptions(true, "1-5", "64-128", "0-5", "12")) }
            val out = CoreOutboundBuilder.toOutboundQyProxy(p)!!
            assertNull(out.streamSettings!!.security)
            assertEquals("tcp", out.streamSettings!!.network)
            val json = JsonParser.parseString(JsonUtil.toJson(out)).asJsonObject
            val stream = json.getAsJsonObject("streamSettings")
            val settings = if (role == "cn2_download") {
                assertFalse(stream.has("finalmask"))
                json.getAsJsonObject("settings").getAsJsonObject("tcpFragment")
            } else {
                assertFalse(json.getAsJsonObject("settings").has("tcpFragment"))
                val mask = stream.getAsJsonObject("finalmask")
                assertFalse(mask.has("udp"))
                val tcp = mask.getAsJsonArray("tcp")
                assertEquals(1, tcp.size())
                assertEquals("fragment", tcp[0].asJsonObject["type"].asString)
                tcp[0].asJsonObject.getAsJsonObject("settings")
            }
            assertEquals("1-5", settings["packets"].asString)
            assertEquals("64-128", settings["length"].asString)
            assertEquals("0-5", settings["delay"].asString)
            assertEquals("12", settings["maxSplit"].asString)
            assertEquals(role, out.settings!!.role)
            assertFalse(out.mux!!.enabled)
        }
    }

    @Test fun downloadDefaultsAreAppliedAfterNegotiationAndOldDisabledNodesHaveNoNativeMask() {
        val p = profile().apply { qyProxy = qyProxy!!.copy(role = "cn2_download", tcpFragment = QyProxyFragmentOptions(true)) }
        val out = CoreOutboundBuilder.toOutboundQyProxy(p)!!
        assertNull(out.streamSettings!!.finalmask)
        assertEquals("1-3", out.settings!!.tcpFragment!!.packets)
        assertEquals("50-100", out.settings!!.tcpFragment!!.length)
        assertEquals("10-20", out.settings!!.tcpFragment!!.delay)
        assertEquals("10", out.settings!!.tcpFragment!!.maxSplit)
        p.qyProxy = p.qyProxy!!.copy(tcpFragment = null)
        assertNull(CoreOutboundBuilder.toOutboundQyProxy(p)!!.settings!!.tcpFragment)
        p.qyProxy = p.qyProxy!!.copy(tcpFragment = QyProxyFragmentOptions(false, length = "unfinished"))
        assertNull(CoreOutboundBuilder.toOutboundQyProxy(p)!!.settings!!.tcpFragment)
    }

    @Test fun defaultOffAndPrimaryKeepTheirOriginalTransportAndInvalidEnabledSettingsFail() {
        for (role in listOf("primary", "cn2", "cn2_download")) {
            val p = profile().apply { qyProxy = qyProxy!!.copy(role = role) }
            assertNull(CoreOutboundBuilder.toOutboundQyProxy(p)!!.streamSettings!!.finalmask)
            p.qyProxy = p.qyProxy!!.copy(tcpFragment = QyProxyFragmentOptions(false, length = "unfinished"))
            assertNull(CoreOutboundBuilder.toOutboundQyProxy(p)!!.streamSettings!!.finalmask)
        }
        for (invalid in listOf(
            profile().apply { qyProxy = qyProxy!!.copy(role = "primary", tcpFragment = QyProxyFragmentOptions(true)) },
            profile().apply { qyProxy = qyProxy!!.copy(tcpFragment = QyProxyFragmentOptions(true, packets = "tlshello")) },
            profile().apply { qyProxy = qyProxy!!.copy(tcpFragment = QyProxyFragmentOptions(true, interval = "1001")) }
        )) assertNull(CoreOutboundBuilder.toOutboundQyProxy(invalid))
    }
}
