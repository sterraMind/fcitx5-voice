package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 监听地址解析（openspec asr-server-bind-address）：接口列表注入，覆盖自动、
 * 所有接口、指定地址与 IPv4 校验分支。
 */
class AsrServerBindTest {

    private fun nic(name: String, vararg addresses: String) = AsrServerInterface(name, addresses.toList())

    @Test
    fun autoPrefersTailscaleIpv4() {
        val result = AsrServerBind.resolve(
            AsrServerSettings(bindMode = AsrServerBindMode.AUTO),
            listOf(
                nic("wlan0", "192.168.1.23"),
                nic("tailscale0", "100.64.0.8"),
            ),
        )
        assertTrue(result is AsrServerBindResult.Bound)
        result as AsrServerBindResult.Bound
        assertEquals("100.64.0.8", result.host)
        assertEquals("100.64.0.8", result.displayHost)
    }

    @Test
    fun autoIgnoresTailscaleLoopbackOnlyAddresses() {
        val result = AsrServerBind.resolve(
            AsrServerSettings(bindMode = AsrServerBindMode.AUTO),
            listOf(nic("tailscale0", "127.0.0.1")),
        )
        assertTrue(result is AsrServerBindResult.Bound)
        result as AsrServerBindResult.Bound
        assertEquals(AsrServerBind.DEFAULT_HOST, result.host)
        // 回环地址不能作为「本机地址」提示。
        assertEquals("0.0.0.0", result.displayHost)
    }

    @Test
    fun autoFallsBackToWildcardWhenNoTailscale() {
        val result = AsrServerBind.resolve(
            AsrServerSettings(bindMode = AsrServerBindMode.AUTO),
            listOf(nic("wlan0", "192.168.1.23")),
        )
        assertTrue(result is AsrServerBindResult.Bound)
        result as AsrServerBindResult.Bound
        assertEquals("0.0.0.0", result.host)
        // 提示地址取本机第一个可达地址，与设置页、通知的显示一致。
        assertEquals("192.168.1.23", result.displayHost)
    }

    @Test
    fun autoWithoutAnyInterfaceBindsWildcard() {
        val result = AsrServerBind.resolve(AsrServerSettings(), emptyList())
        assertTrue(result is AsrServerBindResult.Bound)
        result as AsrServerBindResult.Bound
        assertEquals("0.0.0.0", result.host)
        assertEquals("0.0.0.0", result.displayHost)
    }

    @Test
    fun allInterfacesBindsWildcard() {
        val result = AsrServerBind.resolve(
            AsrServerSettings(bindMode = AsrServerBindMode.ALL),
            listOf(nic("wlan0", "192.168.1.23"), nic("tailscale0", "100.64.0.8")),
        )
        assertTrue(result is AsrServerBindResult.Bound)
        result as AsrServerBindResult.Bound
        assertEquals("0.0.0.0", result.host)
        assertEquals("192.168.1.23", result.displayHost)
    }

    @Test
    fun customAcceptsAddressOnLocalInterface() {
        val result = AsrServerBind.resolve(
            AsrServerSettings(bindMode = AsrServerBindMode.CUSTOM, bindHost = "192.168.1.23"),
            listOf(nic("wlan0", "192.168.1.23")),
        )
        assertTrue(result is AsrServerBindResult.Bound)
        result as AsrServerBindResult.Bound
        assertEquals("192.168.1.23", result.host)
        assertEquals("192.168.1.23", result.displayHost)
    }

    @Test
    fun customRejectsAddressNotOnAnyInterface() {
        val result = AsrServerBind.resolve(
            AsrServerSettings(bindMode = AsrServerBindMode.CUSTOM, bindHost = "192.168.1.99"),
            listOf(nic("wlan0", "192.168.1.23")),
        )
        assertEquals(
            AsrServerBindResult.Invalid(AsrServerBindError.NOT_ON_INTERFACE),
            result,
        )
    }

    @Test
    fun customRejectsMalformedIpv4() {
        listOf("192.168.1", "192.168.1.256", "192.168.01.2", "192.168.1.2.", "abc").forEach { host ->
            val result = AsrServerBind.resolve(
                AsrServerSettings(bindMode = AsrServerBindMode.CUSTOM, bindHost = host),
                listOf(nic("wlan0", "192.168.1.23")),
            )
            assertEquals("host=$host", AsrServerBindResult.Invalid(AsrServerBindError.INVALID_FORMAT), result)
        }
    }

    @Test
    fun customRejectsBlankHost() {
        val result = AsrServerBind.resolve(
            AsrServerSettings(bindMode = AsrServerBindMode.CUSTOM, bindHost = "   "),
            listOf(nic("wlan0", "192.168.1.23")),
        )
        assertEquals(AsrServerBindResult.Invalid(AsrServerBindError.EMPTY_HOST), result)
    }

    @Test
    fun ipv4ValidationAcceptsAndRejects() {
        listOf("0.0.0.0", "192.168.1.23", "100.64.0.8", "255.255.255.255", "0.0.0.1").forEach {
            assertTrue("should accept $it", AsrServerBind.isValidIpv4(it))
        }
        listOf(
            "", "1", "1.2", "1.2.3", "1.2.3.4.5", "256.1.1.1", "1.256.1.1",
            "01.2.3.4", "1.2.03.4", "1..3.4", "192.168.1.", "-1.2.3.4", "192. 168.1.2",
        ).forEach {
            assertFalse("should reject $it", AsrServerBind.isValidIpv4(it))
        }
    }
}
