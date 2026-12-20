package com.litemail.app.mail

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val MAIL_PREFS_NAME = "litemail_accounts"
private const val KEY_ACCOUNTS_JSON = "accounts_json"
private const val KEY_PASSWORD_PREFIX = "pwd_"

/**
 * 本地加密存储多账号邮箱设置与授权码 / Outlook OAuth 凭证（Android Keystore MasterKey AES256-GCM）。
 */
class MailAccountStore(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val customPrefs: SharedPreferences? = null
) {
    private val gson = Gson()
    private val accountListType = TypeToken.getParameterized(List::class.java, MailAccount::class.java).type
    private val ioScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val loadCompleted = CompletableDeferred<Unit>()
    private val mutex = Mutex()

    private val prefs: SharedPreferences by lazy {
        customPrefs ?: runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                MAIL_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrElse {
            // Fallback for test environments without Android Keystore provider
            context.applicationContext.getSharedPreferences(MAIL_PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    private val _accounts = MutableStateFlow<List<MailAccount>>(emptyList())
    val accounts: StateFlow<List<MailAccount>> = _accounts.asStateFlow()

    init {
        ioScope.launch {
            runCatching {
                _accounts.value = readAccounts()
            }.also {
                loadCompleted.complete(Unit)
            }
        }
    }

    suspend fun awaitLoaded(): List<MailAccount> {
        loadCompleted.await()
        return _accounts.value
    }

    fun snapshot(): List<MailAccount> = _accounts.value

    suspend fun getPassword(accountId: String): String {
        loadCompleted.await()
        return withContext(ioDispatcher) {
            prefs.getString("$KEY_PASSWORD_PREFIX$accountId", "").orEmpty()
        }
    }

    /**
     * 静默更新本地凭证（例如 Outlook access_token 刷新后回写）。
     * 不修改账号的 updatedAt，也不触发服务器同步，避免每次令牌续期都产生一次账号变更。
     */
    suspend fun updatePasswordSilently(accountId: String, password: String) {
        loadCompleted.await()
        withContext(ioDispatcher) {
            prefs.edit(commit = true) {
                putString("$KEY_PASSWORD_PREFIX$accountId", password)
            }
        }
    }

    suspend fun passwordMap(): Map<String, String> {
        loadCompleted.await()
        return withContext(ioDispatcher) {
            _accounts.value.associate { acc ->
                acc.id to prefs.getString("$KEY_PASSWORD_PREFIX${acc.id}", "").orEmpty()
            }
        }
    }

    suspend fun addAccount(account: MailAccount, password: String): MailAccount {
        loadCompleted.await()
        return mutex.withLock {
            val now = System.currentTimeMillis()
            val current = _accounts.value
            val nextSort = (current.maxOfOrNull { it.sortOrder } ?: -1) + 1
            val shouldBeDefault = current.isEmpty() || account.isDefault
            val normalized = account.copy(
                address = account.address.trim(),
                displayName = account.displayName.trim(),
                alias = account.alias.trim(),
                sortOrder = nextSort,
                isDefault = shouldBeDefault,
                updatedAt = now
            )
            val updated = normalizeAccounts(
                current.map {
                    if (shouldBeDefault && it.isDefault) {
                        it.copy(isDefault = false, updatedAt = maxOf(now, it.updatedAt + 1))
                    } else {
                        it
                    }
                } + normalized
            )
            withContext(ioDispatcher) {
                prefs.edit(commit = true) {
                    putString("$KEY_PASSWORD_PREFIX${normalized.id}", password)
                    putString(KEY_ACCOUNTS_JSON, gson.toJson(updated))
                }
            }
            _accounts.value = updated
            updated.first { it.id == normalized.id }
        }
    }

    suspend fun updateAccount(account: MailAccount, newPassword: String? = null): MailAccount {
        loadCompleted.await()
        return mutex.withLock {
            val now = System.currentTimeMillis()
            val current = _accounts.value
            val makeDefault = account.isDefault
            val updated = normalizeAccounts(
                current.map { existing ->
                    when {
                        existing.id == account.id -> account.copy(
                            address = account.address.trim(),
                            displayName = account.displayName.trim(),
                            alias = account.alias.trim(),
                            updatedAt = maxOf(now, existing.updatedAt + 1)
                        )
                        makeDefault && existing.isDefault -> existing.copy(
                            isDefault = false,
                            updatedAt = maxOf(now, existing.updatedAt + 1)
                        )
                        else -> existing
                    }
                }
            )
            withContext(ioDispatcher) {
                prefs.edit(commit = true) {
                    if (!newPassword.isNullOrEmpty()) {
                        putString("$KEY_PASSWORD_PREFIX${account.id}", newPassword)
                    }
                    putString(KEY_ACCOUNTS_JSON, gson.toJson(updated))
                }
            }
            _accounts.value = updated
            updated.first { it.id == account.id }
        }
    }

    suspend fun deleteAccount(accountId: String) {
        loadCompleted.await()
        mutex.withLock {
            val current = _accounts.value
            val target = current.firstOrNull { it.id == accountId } ?: return@withLock
            val updated = normalizeAccounts(current.filterNot { it.id == target.id })
            withContext(ioDispatcher) {
                prefs.edit(commit = true) {
                    remove("$KEY_PASSWORD_PREFIX$accountId")
                    putString(KEY_ACCOUNTS_JSON, gson.toJson(updated))
                }
            }
            _accounts.value = updated
        }
    }

    suspend fun setDefaultAccount(accountId: String) {
        loadCompleted.await()
        mutex.withLock {
            val now = System.currentTimeMillis()
            val updated = normalizeAccounts(
                _accounts.value.map { acc ->
                    val nextDefault = acc.id == accountId
                    if (acc.isDefault != nextDefault) {
                        acc.copy(isDefault = nextDefault, updatedAt = maxOf(now, acc.updatedAt + 1))
                    } else {
                        acc
                    }
                }
            )
            persistList(updated)
        }
    }

    suspend fun moveAccount(accountId: String, delta: Int) {
        loadCompleted.await()
        mutex.withLock {
            val list = _accounts.value.toMutableList()
            val index = list.indexOfFirst { it.id == accountId }
            if (index < 0) return@withLock
            val target = (index + delta).coerceIn(0, list.lastIndex)
            if (target == index) return@withLock
            val item = list.removeAt(index)
            list.add(target, item)
            val now = System.currentTimeMillis()
            val updated = list.mapIndexed { idx, acc ->
                if (acc.sortOrder != idx) {
                    acc.copy(sortOrder = idx, updatedAt = maxOf(now, acc.updatedAt + 1))
                } else {
                    acc
                }
            }
            persistList(updated)
        }
    }

    private suspend fun persistList(updated: List<MailAccount>) {
        withContext(ioDispatcher) {
            prefs.edit(commit = true) {
                putString(KEY_ACCOUNTS_JSON, gson.toJson(updated))
            }
        }
        _accounts.value = updated
    }

    private fun readAccounts(): List<MailAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS_JSON, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        val parsed = runCatching { gson.fromJson<List<MailAccount>>(raw, accountListType) }.getOrNull().orEmpty()
        return normalizeAccounts(parsed)
    }

    private fun normalizeAccounts(raw: List<MailAccount>): List<MailAccount> {
        if (raw.isEmpty()) return emptyList()
        val sorted = raw.sortedWith(compareBy<MailAccount> { it.sortOrder }.thenBy { it.createdAt })
        val hasDefault = sorted.any { it.isDefault }
        return sorted.mapIndexed { idx, acc ->
            acc.copy(
                sortOrder = idx,
                isDefault = if (hasDefault) acc.isDefault else idx == 0,
                updatedAt = if (acc.updatedAt > 0L) acc.updatedAt else acc.createdAt
            )
        }
    }
}
