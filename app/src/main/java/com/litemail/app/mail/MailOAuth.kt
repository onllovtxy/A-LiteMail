package com.litemail.app.mail

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

private fun JsonObject.stringValue(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString

private fun JsonObject.longValue(key: String): Long? =
    runCatching { get(key)?.asLong }.getOrNull()

/**
 * Outlook / Microsoft 365 的 OAuth 凭证。
 *
 * Outlook 已停用 IMAP/SMTP 基本认证，只能用 Microsoft OAuth（XOAUTH2）。
 * 凭证以 JSON 形式保存在本机加密的「密码」槽位中（[MailAccountStore] 的 AES256-GCM 存储），
 * 但**不会**随账号同步上传到服务器（服务器密码字段上限 512 字符，且 refresh_token 属于高敏凭证）。
 */
data class OutlookCredential(
    val refreshToken: String,
    val accessToken: String = "",
    val expiresAtMillis: Long = 0L
) {
    fun isAccessTokenUsable(nowMillis: Long = System.currentTimeMillis()): Boolean =
        accessToken.isNotBlank() && expiresAtMillis > nowMillis + ACCESS_TOKEN_SKEW_MS

    fun withToken(token: OutlookToken, nowMillis: Long = System.currentTimeMillis()): OutlookCredential =
        copy(
            refreshToken = token.refreshToken?.takeIf { it.isNotBlank() } ?: refreshToken,
            accessToken = token.accessToken,
            expiresAtMillis = nowMillis + token.expiresInSeconds.coerceAtLeast(0L) * 1000L - ACCESS_TOKEN_SKEW_MS
        )

    fun toJson(): String = JsonObject().apply {
        addProperty("refreshToken", refreshToken)
        addProperty("accessToken", accessToken)
        addProperty("expiresAtMillis", expiresAtMillis)
    }.toString()

    companion object {
        /** 提前 5 分钟视为过期，避免临界时刻拿着过期 token 去连服务器。 */
        const val ACCESS_TOKEN_SKEW_MS = 5 * 60 * 1000L

        fun fromJson(raw: String): OutlookCredential? {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("{")) return null
            return runCatching {
                val obj = JsonParser.parseString(trimmed).asJsonObject
                val refresh = obj.stringValue("refreshToken").orEmpty()
                if (refresh.isBlank()) {
                    null
                } else {
                    OutlookCredential(
                        refreshToken = refresh,
                        accessToken = obj.stringValue("accessToken").orEmpty(),
                        expiresAtMillis = obj.longValue("expiresAtMillis") ?: 0L
                    )
                }
            }.getOrNull()
        }

        fun fromToken(token: OutlookToken, nowMillis: Long = System.currentTimeMillis()): OutlookCredential? {
            val refresh = token.refreshToken?.takeIf { it.isNotBlank() } ?: return null
            return OutlookCredential(refreshToken = refresh).withToken(token, nowMillis)
        }
    }
}

/** Microsoft 设备代码流返回的待授权信息（用户需在浏览器输入 [userCode]）。 */
data class OutlookDeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresInSeconds: Int,
    val intervalSeconds: Int,
    val message: String
)

data class OutlookToken(
    val accessToken: String,
    val refreshToken: String?,
    val expiresInSeconds: Long
)

/** RFC 7636 PKCE 工具：授权码 + code_verifier 换 token，公开客户端无需 client_secret。 */
internal object OutlookPkce {
    fun generateVerifier(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun challenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }
}

/**
 * 回环地址（loopback）授权会话。
 *
 * 在 127.0.0.1 的随机端口启动临时 HTTP 服务，浏览器完成 Microsoft 登录后会被重定向到
 * `http://localhost:<port>/?code=...`，App 捕获授权码后换取 token。
 * Azure 应用注册只需登记 `http://localhost`（「移动和桌面应用程序」平台），
 * 按 RFC 8252 §7.3 回环地址端口可任意变化。
 */
class OutlookLoopbackSession internal constructor(
    val authorizeUrl: String,
    val redirectUri: String,
    internal val codeVerifier: String,
    internal val server: ServerSocket
) : Closeable {
    override fun close() {
        runCatching { server.close() }
    }
}

/**
 * Outlook 客户端 ID 配置。client_id 是 Azure 应用注册里的「应用程序(客户端) ID」，由用户在设置页自行填写。
 * 存在普通 SharedPreferences 中即可（client_id 本身不是机密），不随账号同步。
 */
object OutlookOAuthSettings {
    private const val PREFS_NAME = "litemail_outlook_oauth"
    private const val KEY_CLIENT_ID = "client_id"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun clientId(context: Context): String =
        prefs(context).getString(KEY_CLIENT_ID, "").orEmpty().trim()

    fun saveClientId(context: Context, clientId: String) {
        prefs(context).edit(commit = true) { putString(KEY_CLIENT_ID, clientId.trim()) }
    }
}

/**
 * Microsoft 身份平台（v2.0）OAuth 客户端。
 *
 * 主流程：授权码 + PKCE + 回环地址回调（[beginLoopbackAuthorization] / [awaitLoopbackAuthorization]）：
 * 1. 在 127.0.0.1 随机端口起临时 HTTP 服务，生成 authorize URL；
 * 2. 用户在浏览器登录，Microsoft 重定向回 `http://localhost:<port>`；
 * 3. App 收到授权码后用 code_verifier 换取 access_token + refresh_token。
 *
 * 备用流程：设备代码流（[requestDeviceCode] / [awaitAuthorization]），需要应用允许公共客户端流。
 *
 * access_token 过期后调用 [refresh] 用 refresh_token 续期。
 */
class OutlookOAuthClient(
    private val clientIdProvider: () -> String
) {
    companion object {
        /** IMAP / SMTP 的 OAuth scope；offline_access 用于获取 refresh_token。 */
        const val SCOPE =
            "offline_access https://outlook.office.com/IMAP.AccessAsUser.All https://outlook.office.com/SMTP.Send"

        private const val AUTHORITY = "https://login.microsoftonline.com/common/oauth2/v2.0"
        private const val AUTHORIZE_URL = "$AUTHORITY/authorize"
        private const val DEVICE_CODE_URL = "$AUTHORITY/devicecode"
        private const val TOKEN_URL = "$AUTHORITY/token"
        private const val AUTH_TIMEOUT_MS = 5 * 60 * 1000L
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
    }

    private fun requireClientId(): String {
        val clientId = clientIdProvider().trim()
        if (clientId.isEmpty()) {
            throw IllegalStateException("尚未配置 Outlook 客户端 ID，请先在「账号管理 → Outlook 客户端 ID」中填写 Azure 应用的 client_id。")
        }
        return clientId
    }

    /**
     * 启动回环地址监听并生成授权 URL（不发起网络请求）。
     * 调用方随后应打开 [OutlookLoopbackSession.authorizeUrl]，并调用 [awaitLoopbackAuthorization] 等待授权码。
     */
    fun beginLoopbackAuthorization(): OutlookLoopbackSession {
        val clientId = requireClientId()
        val server = try {
            ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).apply {
                soTimeout = AUTH_TIMEOUT_MS.toInt()
            }
        } catch (e: Exception) {
            throw IllegalStateException("无法在回环地址启动 Outlook 登录服务：${e.message ?: "未知错误"}")
        }
        val redirectUri = "http://localhost:${server.localPort}"
        val verifier = OutlookPkce.generateVerifier()
        val authorizeUrl = Uri.parse(AUTHORIZE_URL).buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("response_mode", "query")
            .appendQueryParameter("scope", SCOPE)
            .appendQueryParameter("code_challenge", OutlookPkce.challenge(verifier))
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("prompt", "select_account")
            .build()
            .toString()
        return OutlookLoopbackSession(authorizeUrl, redirectUri, verifier, server)
    }

    /** 等待浏览器重定向到回环地址并带回授权码，然后换取 token。 */
    suspend fun awaitLoopbackAuthorization(session: OutlookLoopbackSession): OutlookToken {
        val code = withContext(Dispatchers.IO) { awaitLoopbackCode(session) }
        return exchangeAuthorizationCode(session, code)
    }

    /** 阻塞在回环服务上等待浏览器回调，请在 IO 线程调用。 */
    private fun awaitLoopbackCode(session: OutlookLoopbackSession): String {
        val deadline = System.currentTimeMillis() + AUTH_TIMEOUT_MS
        while (true) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) {
                throw IllegalStateException("等待浏览器授权超时，请重新点击「使用 Microsoft 账号登录」。")
            }
            val socket = try {
                session.server.soTimeout = remaining.toInt().coerceAtLeast(1000)
                session.server.accept()
            } catch (e: SocketTimeoutException) {
                throw IllegalStateException("等待浏览器授权超时，请重新点击「使用 Microsoft 账号登录」。")
            } catch (e: SocketException) {
                throw IllegalStateException("Outlook 授权已取消。")
            }
            val outcome: String? = socket.use { conn ->
                conn.soTimeout = 5000
                val requestLine = runCatching {
                    conn.getInputStream().bufferedReader(Charsets.UTF_8).readLine()
                }.getOrNull().orEmpty()
                val target = requestLine.split(' ').getOrNull(1).orEmpty()
                val query = target.substringAfter('?', "")
                val params = Uri.parse("http://localhost/?$query")
                val code = params.getQueryParameter("code")
                val error = params.getQueryParameter("error")
                if (code.isNullOrBlank() && error.isNullOrBlank()) {
                    // 浏览器可能还会请求 /favicon.ico 等，忽略后继续等待
                    respond(conn, 404, "Not Found", "<html><body>Not Found</body></html>")
                    null
                } else if (code.isNullOrBlank()) {
                    val message = describeAuthorizeError(error, params.getQueryParameter("error_description"))
                    respond(conn, 200, "OK", callbackPage(success = false, message = message))
                    throw IllegalStateException(message)
                } else {
                    respond(
                        conn,
                        200,
                        "OK",
                        callbackPage(success = true, message = "登录成功，可以关闭此页面并返回 LiteMail 了。")
                    )
                    code
                }
            }
            if (outcome != null) return outcome
        }
    }

    private suspend fun exchangeAuthorizationCode(session: OutlookLoopbackSession, code: String): OutlookToken {
        val form = mapOf(
            "grant_type" to "authorization_code",
            "client_id" to requireClientId(),
            "code" to code,
            "redirect_uri" to session.redirectUri,
            "code_verifier" to session.codeVerifier,
            "scope" to SCOPE
        )
        val (status, json) = withContext(Dispatchers.IO) { postJson(TOKEN_URL, form) }
        val accessToken = json.stringValue("access_token")
        if (accessToken.isNullOrBlank()) {
            throw IllegalStateException(describeError(json, status))
        }
        return OutlookToken(
            accessToken = accessToken,
            refreshToken = json.stringValue("refresh_token"),
            expiresInSeconds = json.longValue("expires_in") ?: 3600L
        )
    }

    private fun respond(socket: Socket, status: Int, reason: String, html: String) {
        val body = html.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $status $reason\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        runCatching {
            socket.getOutputStream().apply {
                write(header.toByteArray(Charsets.US_ASCII))
                write(body)
                flush()
            }
        }
    }

    private fun callbackPage(success: Boolean, message: String): String {
        val title = if (success) "登录成功" else "登录失败"
        val color = if (success) "#0a7d32" else "#b3261e"
        val safeMessage = message
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        return "<!doctype html><html><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<title>$title</title></head>" +
            "<body style=\"font-family:-apple-system,sans-serif;text-align:center;padding:56px 24px;color:#222\">" +
            "<h2 style=\"color:$color\">$title</h2><p>$safeMessage</p></body></html>"
    }

    private fun describeAuthorizeError(error: String?, description: String?): String {
        val detail = description.orEmpty().trim().take(160)
        return when (error) {
            "access_denied" -> "你已取消 Microsoft 授权。"
            "invalid_client", "unauthorized_client" ->
                "Microsoft 应用配置无效：请检查「账号管理 → Outlook 客户端 ID」是否填写正确。"
            else -> when {
                detail.isNotBlank() -> "Microsoft 授权失败：$detail"
                else -> "Microsoft 授权失败（${error ?: "未知错误"}）。"
            }
        }
    }

    /** 阻塞网络请求，请在 IO 线程调用。 */
    fun requestDeviceCode(): OutlookDeviceCode {
        val form = mapOf(
            "client_id" to requireClientId(),
            "scope" to SCOPE
        )
        val (status, json) = postJson(DEVICE_CODE_URL, form)
        val deviceCode = json.stringValue("device_code")
        val userCode = json.stringValue("user_code")
        if (status !in 200..299 || deviceCode.isNullOrBlank() || userCode.isNullOrBlank()) {
            throw IllegalStateException(describeError(json, status))
        }
        return OutlookDeviceCode(
            deviceCode = deviceCode,
            userCode = userCode,
            verificationUri = json.stringValue("verification_uri") ?: "https://microsoft.com/devicelogin",
            expiresInSeconds = (json.longValue("expires_in") ?: 900L).toInt(),
            intervalSeconds = (json.longValue("interval") ?: 5L).toInt(),
            message = json.stringValue("message").orEmpty()
        )
    }

    /** 轮询等待用户在浏览器完成登录；协程取消即停止轮询。 */
    suspend fun awaitAuthorization(device: OutlookDeviceCode): OutlookToken {
        val clientId = requireClientId()
        val deadline = System.currentTimeMillis() + device.expiresInSeconds.coerceAtLeast(60) * 1000L
        var intervalMs = device.intervalSeconds.coerceAtLeast(1) * 1000L
        while (true) {
            if (System.currentTimeMillis() > deadline) {
                throw IllegalStateException("设备代码已过期，请重新点击「使用 Microsoft 账号登录」。")
            }
            delay(intervalMs)
            val form = mapOf(
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                "client_id" to clientId,
                "device_code" to device.deviceCode
            )
            val (status, json) = withContext(Dispatchers.IO) { postJson(TOKEN_URL, form) }
            val accessToken = json.stringValue("access_token")
            if (!accessToken.isNullOrBlank()) {
                return OutlookToken(
                    accessToken = accessToken,
                    refreshToken = json.stringValue("refresh_token"),
                    expiresInSeconds = json.longValue("expires_in") ?: 3600L
                )
            }
            when (json.stringValue("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> intervalMs += 5000L
                "authorization_declined" ->
                    throw IllegalStateException("你已在 Microsoft 登录页拒绝授权。")
                "expired_token" ->
                    throw IllegalStateException("设备代码已过期，请重新点击「使用 Microsoft 账号登录」。")
                "bad_verification_code" ->
                    throw IllegalStateException("设备代码无效，请重新点击「使用 Microsoft 账号登录」。")
                else -> throw IllegalStateException(describeError(json, status))
            }
        }
    }

    /** 用 refresh_token 换取新的 access_token。 */
    suspend fun refresh(refreshToken: String): OutlookToken {
        val form = mapOf(
            "grant_type" to "refresh_token",
            "client_id" to requireClientId(),
            "refresh_token" to refreshToken,
            "scope" to SCOPE
        )
        val (status, json) = withContext(Dispatchers.IO) { postJson(TOKEN_URL, form) }
        val accessToken = json.stringValue("access_token")
        if (accessToken.isNullOrBlank()) {
            throw IllegalStateException(describeError(json, status))
        }
        return OutlookToken(
            accessToken = accessToken,
            refreshToken = json.stringValue("refresh_token"),
            expiresInSeconds = json.longValue("expires_in") ?: 3600L
        )
    }

    /** 阻塞网络请求（stdlib HttpURLConnection，无 OkHttp 依赖），调用方需保证在 IO 线程。 */
    private fun postJson(url: String, form: Map<String, String>): Pair<Int, JsonObject> {
        val payload = form.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }.toByteArray(Charsets.UTF_8)
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            setFixedLengthStreamingMode(payload.size)
        }
        try {
            conn.outputStream.use { it.write(payload) }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
            if (json == null) {
                throw IllegalStateException(
                    if (status in 200..299) {
                        "Microsoft 登录服务返回了无法解析的响应。"
                    } else {
                        "Microsoft 登录服务请求失败（HTTP $status），请检查网络后重试。"
                    }
                )
            }
            return status to json
        } finally {
            conn.disconnect()
        }
    }

    private fun describeError(json: JsonObject, status: Int): String {
        val code = json.stringValue("error").orEmpty()
        val detail = json.stringValue("error_description").orEmpty()
        val message = when (code) {
            "invalid_client", "unauthorized_client" -> when {
                detail.contains("client_secret", ignoreCase = true) ||
                    detail.contains("AADSTS7000218", ignoreCase = true) ->
                    "Azure 应用被当作机密客户端：请在「身份验证」→「添加平台」→「移动和桌面应用程序」中勾选 http://localhost（该平台不要配置客户端密码）。"
                detail.contains("redirect_uri", ignoreCase = true) ||
                    detail.contains("AADSTS50011", ignoreCase = true) ->
                    "Azure 应用未登记回环地址：请在「身份验证」→「移动和桌面应用程序」中勾选 http://localhost。"
                detail.contains("AADSTS700016", ignoreCase = true) ->
                    "找不到对应的 Azure 应用：请检查「账号管理 → Outlook 客户端 ID」是否填写正确。"
                else ->
                    "Microsoft 应用配置无效：请检查「账号管理 → Outlook 客户端 ID」是否填写正确。"
            }
            "invalid_grant" ->
                "Outlook 授权已过期或被撤销，请重新登录 Microsoft 账号。"
            "authorization_declined" -> "你已在 Microsoft 登录页拒绝授权。"
            "expired_token", "code_expired" -> "设备代码已过期，请重新点击「使用 Microsoft 账号登录」。"
            "bad_verification_code" -> "设备代码无效，请重新点击「使用 Microsoft 账号登录」。"
            "invalid_request" ->
                "Microsoft 登录请求无效：${detail.take(120).ifBlank { code }}"
            else -> ""
        }
        if (message.isNotBlank()) return message
        val raw = detail.ifBlank { code }
        return if (raw.isNotBlank()) {
            "Microsoft 登录失败：${raw.take(160)}"
        } else {
            "Microsoft 登录失败（HTTP $status）。"
        }
    }
}
