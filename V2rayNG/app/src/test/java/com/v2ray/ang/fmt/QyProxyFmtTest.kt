package com.v2ray.ang.fmt

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.QyProxyOptions
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.util.JsonUtil
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class QyProxyFmtTest {
    private fun profile(role: String = QyProxyFmt.CN2) = ProfileItem.create(EConfigType.QYPROXY).apply {
        server = "198.51.100.7"
        serverPort = "7025"
        username = "test:name+%"
        password = "test:secret+%"
        remarks = "CN2 香港+%"
        qyProxy = QyProxyOptions(role, "device+%", 19535, 21254, gameArea = "hk", zone = "zone+%")
    }

    @Test fun allThreeRolesRoundTripAllNegotiationFieldsAndSpecialCharacters() {
        for (role in listOf("primary", QyProxyFmt.CN2, QyProxyFmt.CN2_DOWNLOAD)) {
            val original = profile(role)
            val restored = QyProxyFmt.parse(AppConfig.QYPROXY + QyProxyFmt.toUri(original))!!
            assertEquals(original.server, restored.server)
            assertEquals(original.serverPort, restored.serverPort)
            assertEquals(original.username, restored.username)
            assertEquals(original.password, restored.password)
            assertEquals(original.remarks, restored.remarks)
            assertEquals(original.qyProxy, restored.qyProxy)
            assertEquals(EConfigType.QYPROXY, restored.configType)
        }
    }

    @Test fun missingRequiredAndUnsupportedOrAmbiguousUriFieldsFail() {
        val base = "qyproxy://test-user:test-secret@cn2.example.test:7025?role=cn2&sn=device&game-id=456&server-id=123"
        assertNotNull(QyProxyFmt.parse(base))
        listOf(base.replace("role=cn2", "role=unknown"), base.replace("role=cn2", "role=cn2&role=cn2_download"),
            base.replace("sn=device", "sn="), base.replace("game-id=456", "game-id=0"),
            base.replace("game-id=456", "game-id=4294967296"), base.replace("server-id=123", "server-id=-1"),
            base.replace(":7025", ":65536"), base.replace("test-user:test-secret", "test-user"),
            base.replace("cn2.example.test", "[::1]"), base + "&client-type=bad", base + "&tls=true", base + "&sn=other",
            base.replace("qyproxy:", "socks:"), base.replace(":7025?", ":7025/path?"), base.replace("device", "%00"))
            .forEach { assertNull(QyProxyFmt.parse(it), it) }
    }

    @Test fun validatesByteLimitsUnsignedIdsAndRawUsernameComposition() {
        assertTrue(QyProxyFmt.isValid(profile().apply { qyProxy = qyProxy!!.copy(gameId = 0xffffffffL, serverId = 0xffffffffL) }))
        val invalid = listOf(
            profile().apply { username = "already&20&456&device" }, profile().apply { password = " " },
            profile().apply { password = "秘".repeat(43) }, profile().apply { username = "x".repeat(129) },
            profile().apply { qyProxy = qyProxy!!.copy(sn = "bad&device") },
            profile().apply { qyProxy = qyProxy!!.copy(clientType = 0) },
            profile().apply { qyProxy = qyProxy!!.copy(gameArea = "") },
            profile().apply { qyProxy = qyProxy!!.copy(product = "") },
            profile().apply { qyProxy = qyProxy!!.copy(version = "") },
            profile().apply { qyProxy = qyProxy!!.copy(zone = "x".repeat(129)) },
            profile().apply { qyProxy = null })
        invalid.forEach { assertFalse(QyProxyFmt.isValid(it)) }
    }

    @Test fun backupSerializationPreservesAllRolesAndMetadata() {
        for (role in listOf("primary", QyProxyFmt.CN2, QyProxyFmt.CN2_DOWNLOAD)) {
            val original = profile(role)
            val restored = JsonUtil.fromJson(JsonUtil.toJson(original), ProfileItem::class.java)!!
            assertEquals(original, restored)
        }
        assertEquals(12, EConfigType.fromInt(12)?.value)
    }

    @Test fun precedingReleasedCn2ProfileAndSharesWithoutRoleKeepCn2Defaults() {
        val previous = """{"configVersion":4,"configType":"QYPROXY","subscriptionId":"old-group","addedTime":1791727200000,"remarks":"old CN2","server":"198.51.100.7","serverPort":"7025","username":"old-user","password":"old-secret","qyProxy":{"role":"cn2","sn":"old-device","gameId":456,"serverId":123,"clientType":20,"gameArea":"hk","zone":"sg","product":"hy-android","version":"1.0.0"}}"""
        val restored = JsonUtil.fromJson(previous, ProfileItem::class.java)!!
        assertEquals(QyProxyFmt.CN2, restored.qyProxy!!.role)
        assertEquals("sg", restored.qyProxy!!.zone)
        assertEquals(restored.qyProxy, QyProxyFmt.parse(AppConfig.QYPROXY + QyProxyFmt.toUri(restored))!!.qyProxy)
        val withoutRole = "qyproxy://old-user:old-secret@198.51.100.7:7025?sn=old-device&game-id=456&server-id=123"
        assertEquals(QyProxyFmt.CN2, QyProxyFmt.parse(withoutRole)!!.qyProxy!!.role)
    }

    @Test fun precedingReleasedPrivateSocksAndHttpProfilesRemainReadable() {
        val previous = """{"configVersion":4,"configType":"PRIVATE_SOCKS","remarks":"old node","server":"198.51.100.7","serverPort":"10800","username":"old-user","password":"old-secret","cmccProtocol":"0x82"}"""
        val restored = JsonUtil.fromJson(previous, ProfileItem::class.java)!!
        assertEquals(EConfigType.PRIVATE_SOCKS, restored.configType)
        assertEquals("0x82", restored.cmccProtocol)
        assertNull(restored.qyProxy)
        assertNotNull(CmccSocksFmt.parse(AppConfig.CMCC_SOCKS + CmccSocksFmt.toUri(restored)))
        val http = JsonUtil.fromJson("""{"configVersion":4,"configType":"HTTP","server":"198.51.100.8","serverPort":"8080","httpHeaders":{"Host":"example.test"}}""", ProfileItem::class.java)!!
        assertEquals(mapOf("Host" to "example.test"), http.httpHeaders)
        assertNull(http.qyProxy)
    }

    @Test
    fun invalidRoleCannotBeExported() {
        assertThrows(IllegalArgumentException::class.java) { QyProxyFmt.toUri(profile("unknown")) }
    }

    @Test fun retiredTrialShareParametersAreIgnoredAndRemovedOnExport() {
        for (role in listOf(QyProxyFmt.CN2, QyProxyFmt.CN2_DOWNLOAD)) {
            val base = "qyproxy://test-user:test-secret@198.51.100.7:7025?role=$role&sn=test-device&game-id=456&server-id=123"
            val original = QyProxyFmt.parse(base)!!
            for (extra in listOf(
                "&fragment=1&fragment-packets=1-3&fragment-length=50-100&fragment-interval=10-20&fragment-max-split=10",
                "&fragment=0&fragment-length=unfinished&fragment-interval=")) {
                val restored = QyProxyFmt.parse(base + extra)!!
                assertEquals(original.qyProxy, restored.qyProxy)
                assertEquals(original.username, restored.username)
                assertEquals(original.password, restored.password)
                assertEquals(QyProxyFmt.toUri(original), QyProxyFmt.toUri(restored))
                assertFalse(QyProxyFmt.toUri(restored).contains("fragment"))
            }
            assertNull(QyProxyFmt.parse(base + "&fragment-unknown=1"))
            assertNull(QyProxyFmt.parse(base + "&fragment=1&fragment=0"))
        }
    }
}
