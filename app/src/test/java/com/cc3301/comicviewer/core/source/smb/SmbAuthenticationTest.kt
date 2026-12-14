package com.cc3301.comicviewer.core.source.smb

import org.junit.Assert.assertEquals
import org.junit.Test

/** 认证上下文：用户名为空 = Guest 匿名访问；填了用户名才用密码与域。 */
class SmbAuthenticationTest {

    @Test
    fun `用户名为空走 Guest 密码与域都不参与`() {
        val context = smbAuthentication(
            SmbConnectionConfig(host = "nas", share = "", password = "ignored", domain = "WORKGROUP"),
        )

        assertEquals("Guest", context.username)
        assertEquals(0, context.password.size)
        assertEquals(null, context.domain)
    }

    @Test
    fun `填了用户名用密码与域`() {
        val context = smbAuthentication(
            SmbConnectionConfig(host = "nas", share = "comics", username = "reader", password = "s3cret", domain = "WORKGROUP"),
        )

        assertEquals("reader", context.username)
        assertEquals("s3cret", String(context.password))
        assertEquals("WORKGROUP", context.domain)
    }
}
