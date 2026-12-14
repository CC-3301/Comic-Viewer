package com.cc3301.comicviewer.core.source.smb

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ImpersonationLevel
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.share.PipeShare
import java.util.EnumSet

/**
 * 服务器级 SMB 操作：按连接配置建连、认证（用户名为空走 Guest）并枚举共享名。
 *
 * 路径留空（服务器根）的连接靠它枚举共享。一次调用一条独立连接，用完即关，不占会话。
 * SMBJ 没有共享枚举接口，这里经 IPC$ 上的 srvsvc 命名管道发 NetrShareEnum
 * （报文编解码见 [SmbShareEnum]）。
 */
internal class SmbjShareLister(private val config: SmbConnectionConfig) {

    /** 共享名（含 `$` 管理共享，由调用方决定是否过滤）；失败抛异常，由调用方归类 */
    fun shares(): List<String> {
        val client = SMBClient(smbClientConfig())
        var connection: Connection? = null
        return try {
            connection = client.connect(config.host, config.port)
            val session = connection.authenticate(smbAuthentication(config))
            val ipc = session.connectShare(IPC_SHARE)
            if (ipc !is PipeShare) {
                throw SmbException(SmbFailureKind.OTHER, "服务器没有提供 $IPC_SHARE：" + config.host)
            }
            ipc.use { share ->
                share.open(
                    SRVSVC_PIPE,
                    SMB2ImpersonationLevel.Impersonation,
                    EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    null,
                ).use { pipe ->
                    SmbShareEnum.ensureBound(pipe.transact(SmbShareEnum.bindRequest()))
                    SmbShareEnum.parseShares(pipe.transact(SmbShareEnum.shareEnumRequest()))
                }
            }
        } catch (t: Throwable) {
            throw asSmbException(t, config.host)
        } finally {
            runCatching { connection?.close() }
            runCatching { client.close() }
        }
    }

    private companion object {
        private const val IPC_SHARE = "IPC$"
        private const val SRVSVC_PIPE = "srvsvc"
    }
}
