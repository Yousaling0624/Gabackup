package com.cc.libackupnext.service.alist

import org.junit.Assert.assertEquals
import org.junit.Test

class OpenListPermissionTest {

    /** OpenList 新装 admin 的默认权限：0x71FF，只有 WebDAV 读（bit 8）。 */
    private val defaultAdminPermission = 0x71FF

    @Test
    fun `默认 admin 补齐 WebDAV 管理位`() {
        val next = permissionWithWebDavManage(defaultAdminPermission)

        assertEquals(defaultAdminPermission or PERMISSION_WEBDAV_MANAGE, next)
        assertEquals(29695, next)
    }

    @Test
    fun `已有管理权限时不重复叠加其他位`() {
        val already = defaultAdminPermission or PERMISSION_WEBDAV_MANAGE

        assertEquals(already, permissionWithWebDavManage(already))
    }
}
