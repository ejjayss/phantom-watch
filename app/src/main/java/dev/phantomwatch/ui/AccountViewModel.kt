package dev.phantomwatch.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.phantomwatch.BuildConfig
import dev.phantomwatch.R
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.data.Account
import dev.phantomwatch.data.SettingsKeys
import dev.phantomwatch.data.SettingsRepository
import dev.phantomwatch.di.PushGateway
import dev.phantomwatch.social.AccountRepository
import dev.phantomwatch.social.GoogleAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class AccountUiState(
    val account: Account? = null,
    val handle: String? = null,
    val signedIn: Boolean = false,
    val uid: String? = null,
    val avatarKey: String? = null,
    val busy: Boolean = false,
    @StringRes val errorRes: Int? = null,
    val isDeveloper: Boolean = false,
    val unread: Int = 0,
    val devImageUrl: String = "",
)

internal class AccountViewModel(
    private val repo: AccountRepository,
    private val settings: SettingsRepository,
    private val push: PushGateway,
) : ViewModel() {
    private val _state = MutableStateFlow(AccountUiState())
    val state: StateFlow<AccountUiState> = _state
    private var syncJob: Job? = null

    private fun identity(): Pair<String?, String?> = repo.me() to repo.account()?.email

    private fun same(id: Pair<String?, String?>): Boolean = id == identity()

    init {
        refreshLocal()
    }

    fun refreshLocal() {
        _state.update {
            it.copy(
                account = repo.account(),
                handle = repo.handle(),
                signedIn = repo.me() != null,
                uid = repo.me(),
                avatarKey = repo.avatarKey(),
                isDeveloper = repo.cachedDeveloper(),
            )
        }
    }

    fun signIn(context: Context) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, errorRes = null) }
        viewModelScope.launch {
            try {
                when (val r = GoogleAuth.signIn(context, BuildConfig.GOOGLE_WEB_CLIENT_ID)) {
                    is GoogleAuth.Result.Token -> {
                        val ok = withContext(Dispatchers.IO) { repo.signInWithGoogle(r.idToken) }
                        if (ok) refreshLocal() else _state.update { it.copy(errorRes = R.string.you_sign_in_failed) }
                    }
                    is GoogleAuth.Result.Cancelled -> Unit
                    is GoogleAuth.Result.Failed -> {
                        AppLog.d("google sign-in failed: ${r.reason}")
                        _state.update { it.copy(errorRes = R.string.you_sign_in_failed) }
                    }
                }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    fun signOut() {
        syncJob?.cancel()
        syncJob = null
        repo.signOut()
        _state.update { it.copy(errorRes = null) }
        refreshLocal()
    }

    fun saveName(value: String, done: (Boolean) -> Unit) {
        _state.update { it.copy(busy = true, errorRes = null) }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { repo.updateName(value) }
            if (ok) refreshLocal() else _state.update { it.copy(errorRes = R.string.you_name_failed) }
            _state.update { it.copy(busy = false) }
            done(ok)
        }
    }

    fun syncProfile() {
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            val id = identity()
            val role = withContext(Dispatchers.IO) { repo.loadRole() }
            if (!same(id)) return@launch
            if (role != _state.value.isDeveloper) refreshLocal()
            val snapshot = _state.value
            if (snapshot.account == null && !snapshot.signedIn) return@launch
            syncAvatar(id)
            syncName(id)
            syncNotify(id)
            if (same(id)) push.refreshRegistration()
        }
    }

    private suspend fun syncAvatar(id: Pair<String?, String?>) {
        val local = repo.avatarKey()
        val remote = withContext(Dispatchers.IO) { repo.loadAvatarKey() }
        if (!same(id) || repo.avatarKey() != local) return
        if (local != null && (repo.avatarPending() || remote == null)) {
            val saved = withContext(Dispatchers.IO) { repo.saveAvatarKey(local) }
            if (saved && same(id) && repo.avatarKey() == local) repo.setAvatarPending(false)
        } else if (remote != null && remote != local) {
            repo.setAvatarKey(remote)
            refreshLocal()
        }
    }

    private suspend fun syncName(id: Pair<String?, String?>) {
        val remoteName = withContext(Dispatchers.IO) { repo.loadDisplayName() }
        if (!same(id)) return
        if (remoteName != null && remoteName != repo.account()?.name) {
            repo.setDisplayName(remoteName)
            refreshLocal()
        }
    }

    private suspend fun syncNotify(id: Pair<String?, String?>) {
        val notify = withContext(Dispatchers.IO) { repo.loadNotifyPrefs() } ?: return
        if (!same(id)) return
        settings.setOn(SettingsKeys.NOTIFY_ALL, notify.first)
        settings.setOn(SettingsKeys.NOTIFY_REPLIES, notify.second)
        settings.setOn(SettingsKeys.NOTIFY_MENTIONS, notify.third)
    }

    fun refreshUnread() {
        viewModelScope.launch {
            val n = withContext(Dispatchers.IO) { repo.unreadNotificationCount() }
            _state.update { it.copy(unread = n) }
        }
    }

    fun pickAvatar(key: String) {
        repo.setAvatarKey(key, pending = true)
        refreshLocal()
        viewModelScope.launch {
            if (withContext(Dispatchers.IO) { repo.saveAvatarKey(key) } && repo.avatarKey() == key) {
                repo.setAvatarPending(false)
            }
        }
    }

    fun uploadDeveloperImage(bytes: ByteArray) {
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) { repo.uploadImage(bytes) }
            if (path != null) _state.update { it.copy(devImageUrl = repo.imageUrl(path)) }
        }
    }

    fun setDevImageUrl(url: String) {
        _state.update { it.copy(devImageUrl = url) }
    }

    fun sendAnnouncement(title: String, body: String, image: String, done: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { repo.sendAnnouncement(title, body, image) }
            done(ok)
        }
    }
}
