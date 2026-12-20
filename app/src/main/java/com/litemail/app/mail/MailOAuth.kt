package com.litemail.app.mail

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.net.HttpURLConnection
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
    val expiresInSeconds: Long,
    val scope: String = ""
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
 * 自定义 Scheme（`litemail://oauth/callback`）授权会话。
 *
 * 浏览器完成 Microsoft 登录后会直接重定向回 `litemail://oauth/callback?code=...&state=...`，
 * 由 [com.litemail.app.MainActivity] 的 `intent-filter` 自动拉起 LiteMail 并通过
 * [OutlookOAuthCallback] 把回调 URI 交给等待中的授权协程。
 * 需要在 Azure 应用注册的「身份验证 → 移动和桌面应用程序」登记重定向 URI `litemail://oauth/callback`。
 */
class OutlookAuthSession internal constructor(
    val authorizeUrl: String,
    val redirectUri: String,
    internal val codeVerifier: String,
    internal val state: String
)

/** 进程内 Outlook OAuth 回调分发器（配合 Android `singleTop` deep link 使用）。 */
object OutlookOAuthCallback {
    const val SCHEME = "litemail"
    const val HOST = "oauth"
    const val PATH = "/callback"
    const val REDIRECT_URI = "$SCHEME://$HOST$PATH"

    @Volatile
    private var pending: CompletableDeferred<Uri>? = null

    fun isCallbackUri(uri: Uri?): Boolean =
        uri != null &&
            uri.scheme.equals(SCHEME, ignoreCase = true) &&
            uri.host.equals(HOST, ignoreCase = true) &&
            uri.path == PATH

    internal fun register(): CompletableDeferred<Uri> {
        pending?.cancel()
        return CompletableDeferred<Uri>().also { pending = it }
    }

    internal fun clear(deferred: CompletableDeferred<Uri>) {
        if (pending === deferred) {
            pending = null
        }
    }

    fun cancelPending() {
        pending?.cancel()
        pending = null
    }

    /** 由 Activity 在 `onCreate` / `onNewIntent` 收到回调 URI 时调用。 */
    fun dispatch(uri: Uri): Boolean {
        if (!isCallbackUri(uri)) return false
        val target = pending ?: return false
        pending = null
        return target.complete(uri)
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
 * 主流程：授权码 + PKCE + 自定义 Scheme 回调（[beginAuthorization] / [awaitAppRedirectAuthorization]）：
 * 1. 生成带 PKCE 与随机 state 的 authorize URL 并挂起等待回调；
 * 2. 用户在浏览器登录，Microsoft 重定向回 `litemail://oauth/callback` 自动拉起 LiteMail；
 * 3. App 校验 state 后用 code_verifier 换取 access_token + refresh_token。
 *
 * 备用流程：设备代码流（[requestDeviceCode] / [awaitAuthorization]），需要应用允许公共客户端流。
 *
 * access_token 过期后调用 [refresh] 用 refresh_token 续期。
 */
class OutlookOAuthClient(
    private val clientIdProvider: () -> String
) {
    companion object {
        /** Microsoft Graph 邮件读写与发信权限；offline_access 用于获取 refresh_token。 */
        const val SCOPE =
            "offline_access https://graph.microsoft.com/Mail.ReadWrite https://graph.microsoft.com/Mail.Send"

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
            throw IllegalStateException("还没填写 Outlook 客户端 ID，请先到「设置 → Outlook 客户端 ID」配置。")
        }
        return clientId
    }

    /**
     * 构建自定义 Scheme（`litemail://oauth/callback`）授权会话并生成 authorize URL。
     * 调用方随后应打开 [OutlookAuthSession.authorizeUrl]，并调用 [awaitAppRedirectAuthorization] 等待回调。
     */
    fun beginAuthorization(loginHint: String = ""): OutlookAuthSession {
        val clientId = requireClientId()
        val verifier = OutlookPkce.generateVerifier()
        val state = OutlookPkce.generateVerifier()
        val redirectUri = OutlookOAuthCallback.REDIRECT_URI
        val builder = Uri.parse(AUTHORIZE_URL).buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("response_mode", "query")
            .appendQueryParameter("scope", SCOPE)
            .appendQueryParameter("code_challenge", OutlookPkce.challenge(verifier))
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .appendQueryParameter("prompt", "select_account")
        val hint = loginHint.trim()
        if (hint.contains("@") && !hint.contains(" ")) {
            builder.appendQueryParameter("login_hint", hint)
        }
        val authorizeUrl = builder.build().toString()
        return OutlookAuthSession(authorizeUrl, redirectUri, verifier, state)
    }

    /** 等待浏览器通过 `litemail://oauth/callback` 自动跳回 LiteMail，再换取 token。 */
    suspend fun awaitAppRedirectAuthorization(session: OutlookAuthSession): OutlookToken {
        val deferred = OutlookOAuthCallback.register()
        val callbackUri = try {
            withTimeout(AUTH_TIMEOUT_MS) { deferred.await() }
        } catch (_: TimeoutCancellationException) {
            throw IllegalStateException("等待浏览器授权超时，请重新登录。")
        } finally {
            OutlookOAuthCallback.clear(deferred)
        }
        val code = parseCallbackCode(session, callbackUri)
        return exchangeAuthorizationCode(session, code)
    }

    internal fun parseCallbackCode(session: OutlookAuthSession, callbackUri: Uri): String {
        val returnedState = callbackUri.getQueryParameter("state").orEmpty()
        if (returnedState != session.state) {
            throw IllegalStateException("授权状态校验失败，请重新登录。")
        }
        val error = callbackUri.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            throw IllegalStateException(
                describeAuthorizeError(error, callbackUri.getQueryParameter("error_description"))
            )
        }
        val code = callbackUri.getQueryParameter("code")
        if (code.isNullOrBlank()) {
            throw IllegalStateException("没收到 Microsoft 授权码，请重新登录。")
        }
        return code
    }

    private suspend fun exchangeAuthorizationCode(session: OutlookAuthSession, code: String): OutlookToken {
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
            expiresInSeconds = json.longValue("expires_in") ?: 3600L,
            scope = json.stringValue("scope").orEmpty()
        )
    }

    private fun describeAuthorizeError(error: String?, description: String?): String {
        val detail = description.orEmpty().trim().take(160)
        return when (error) {
            "access_denied" -> "你已取消 Microsoft 授权。"
            "invalid_client", "unauthorized_client" ->
                "Microsoft 应用配置无效，请检查「设置 → Outlook 客户端 ID」。"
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
                throw IllegalStateException("设备代码已过期，请重新登录。")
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
                    expiresInSeconds = json.longValue("expires_in") ?: 3600L,
                    scope = json.stringValue("scope").orEmpty()
                )
            }
            when (json.stringValue("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> intervalMs += 5000L
                "authorization_declined" ->
                    throw IllegalStateException("你已在 Microsoft 登录页拒绝授权。")
                "expired_token" ->
                    throw IllegalStateException("设备代码已过期，请重新登录。")
                "bad_verification_code" ->
                    throw IllegalStateException("设备代码无效，请重新登录。")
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
            expiresInSeconds = json.longValue("expires_in") ?: 3600L,
            scope = json.stringValue("scope").orEmpty()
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
                        "Microsoft 登录服务返回的响应格式不对。"
                    } else {
                        "Microsoft 登录服务请求失败（HTTP $status），请检查网络。"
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
                    "Azure 应用被当作机密客户端：请在「身份验证 → 添加平台 → 移动和桌面应用程序」添加 ${OutlookOAuthCallback.REDIRECT_URI}，且不要配置客户端密码。"
                detail.contains("redirect_uri", ignoreCase = true) ||
                    detail.contains("AADSTS50011", ignoreCase = true) ->
                    "Azure 应用没登记回调地址：请在「身份验证 → 移动和桌面应用程序」添加 ${OutlookOAuthCallback.REDIRECT_URI}。"
                detail.contains("AADSTS700016", ignoreCase = true) ->
                    "找不到对应的 Azure 应用，请检查「设置 → Outlook 客户端 ID」。"
                else ->
                    "Microsoft 应用配置无效，请检查「设置 → Outlook 客户端 ID」。"
            }
            "invalid_grant" ->
                "Outlook 授权已过期或被撤销，请重新登录 Microsoft 账号。"
            "authorization_declined" -> "你已在 Microsoft 登录页拒绝授权。"
            "expired_token", "code_expired" -> "设备代码已过期，请重新登录。"
            "bad_verification_code" -> "设备代码无效，请重新登录。"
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
