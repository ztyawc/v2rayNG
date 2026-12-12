package com.v2ray.ang.core

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.V2rayConfig
import com.v2ray.ang.util.JsonUtil
import org.junit.Assert.*
import org.junit.Test

class CoreConfigManagerQyProxyDownloadDnsTest {
    private fun config(role: String = "cn2_download", protocol: String = "qyproxy", tag: String = AppConfig.TAG_PROXY) = V2rayConfig(
        log = V2rayConfig.LogBean(), inbounds = arrayListOf(),
        outbounds = arrayListOf(V2rayConfig.OutboundBean(tag = tag, protocol = protocol,
            settings = V2rayConfig.OutboundBean.OutSettingsBean(role = role))),
        routing = V2rayConfig.RoutingBean(domainStrategy = "AsIs", rules = arrayListOf(
            V2rayConfig.RoutingBean.RulesBean(outboundTag = AppConfig.TAG_DIRECT, inboundTag = listOf("domestic-stable-id"))
        )),
        dns = V2rayConfig.DnsBean(servers = arrayListOf(
            "https://resolver.example/dns-query",
            V2rayConfig.DnsBean.ServersBean(address = "fakedns", domains = listOf("full:fixture.example")),
            V2rayConfig.DnsBean.ServersBean(address = "223.5.5.5", tag = "domestic-stable-id", skipFallback = true),
            V2rayConfig.DnsBean.ServersBean(address = "1.1.1.1", domains = listOf("full:proxy.example"))
        ))
    )

    @Test fun selectedDownloadUsesIpv4ProxyDnsAndPreservesDirectResolverAndRules() {
        val config = config()
        val direct = config.dns!!.servers!![2]
        val routing = JsonUtil.toJson(config.routing)
        val outbounds = JsonUtil.toJson(config.outbounds)
        CoreConfigManager.configureQyProxyDownloadDns(config)
        val servers = config.dns!!.servers!!
        for (i in listOf(0, 1, 3)) assertEquals("UseIPv4", (servers[i] as V2rayConfig.DnsBean.ServersBean).queryStrategy)
        assertSame(direct, servers[2])
        assertNull((direct as V2rayConfig.DnsBean.ServersBean).queryStrategy)
        assertEquals("fakedns", (servers[1] as V2rayConfig.DnsBean.ServersBean).address)
        assertEquals(listOf("full:fixture.example"), (servers[1] as V2rayConfig.DnsBean.ServersBean).domains)
        assertEquals(routing, JsonUtil.toJson(config.routing))
        assertEquals(outbounds, JsonUtil.toJson(config.outbounds))
        val once = JsonUtil.toJson(config)
        CoreConfigManager.configureQyProxyDownloadDns(config)
        assertEquals(once, JsonUtil.toJson(config))
    }

    @Test fun otherProtocolsRolesAndRoutingOnlyDownloadNodesKeepDnsUnchanged() {
        for (config in listOf(config(role = "cn2"), config(role = "primary"), config(protocol = "vless"),
            config(tag = "routing-guid"))) {
            val before = JsonUtil.toJson(config)
            CoreConfigManager.configureQyProxyDownloadDns(config)
            assertEquals(before, JsonUtil.toJson(config))
        }
    }

    @Test fun absentOrEmptyDnsAndUnrecognizedServerEntriesArePreserved() {
        val config = config(protocol = "QYPROXY")
        config.dns = null
        CoreConfigManager.configureQyProxyDownloadDns(config)
        assertNull(config.dns)
        config.dns = V2rayConfig.DnsBean()
        CoreConfigManager.configureQyProxyDownloadDns(config)
        assertNull(config.dns!!.servers)
        config.dns!!.servers = arrayListOf()
        CoreConfigManager.configureQyProxyDownloadDns(config)
        assertTrue(config.dns!!.servers!!.isEmpty())
        val unknown = mapOf("address" to "custom.example")
        config.dns!!.servers = arrayListOf(unknown)
        CoreConfigManager.configureQyProxyDownloadDns(config)
        assertSame(unknown, config.dns!!.servers!!.single())
    }
}
