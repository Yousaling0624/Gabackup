package com.cc.libackupnext.service.gateway

import com.cc.libackupnext.data.RemoteRepo
import com.cc.libackupnext.data.protocol.FIELD_HOST
import com.cc.libackupnext.data.protocol.LocalProtocol
import com.cc.libackupnext.data.protocol.WebDavProtocol
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlistRepoMatchTest {

    private val webDavUrl = "http://127.0.0.1:5244/dav"

    private fun webDavRepo(host: String) = RemoteRepo(
        protocolKey = WebDavProtocol.key,
        values = mapOf(FIELD_HOST to host)
    )

    @Test
    fun `AList 预填的 WebDAV 地址能认出来`() {
        assertTrue(isBuiltInAlistWebDav(webDavRepo(webDavUrl), webDavUrl))
    }

    @Test
    fun `末尾斜杠和缺省 scheme 不影响判断`() {
        assertTrue(isBuiltInAlistWebDav(webDavRepo("http://127.0.0.1:5244/dav/"), webDavUrl))
        assertTrue(isBuiltInAlistWebDav(webDavRepo("127.0.0.1:5244/dav"), webDavUrl))
    }

    @Test
    fun `同一 host 和端口下的不同路径也算内置 AList`() {
        assertTrue(isBuiltInAlistWebDav(webDavRepo("http://127.0.0.1:5244/dav/quark"), webDavUrl))
    }

    @Test
    fun `端口或主机不同就不是内置 AList`() {
        assertFalse(isBuiltInAlistWebDav(webDavRepo("http://127.0.0.1:5245/dav"), webDavUrl))
        assertFalse(isBuiltInAlistWebDav(webDavRepo("https://example.com/dav"), webDavUrl))
    }

    @Test
    fun `其它协议不参与判断`() {
        val local = RemoteRepo(
            protocolKey = LocalProtocol.key,
            values = mapOf(FIELD_HOST to webDavUrl)
        )

        assertFalse(isBuiltInAlistWebDav(local, webDavUrl))
    }
}
