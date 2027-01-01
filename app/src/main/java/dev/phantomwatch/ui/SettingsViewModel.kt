package dev.phantomwatch.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.phantomwatch.data.SettingsKeys
import dev.phantomwatch.data.SettingsRepository
import dev.phantomwatch.di.PushGateway
import dev.phantomwatch.provider.Resolve
import dev.phantomwatch.social.AccountRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal class SettingsViewModel(
    private val settings: SettingsRepository,
    private val account: AccountRepository,
    private val push: PushGateway,
) : ViewModel() {
    private val _values = MutableStateFlow(settings.snapshot())
    val values: StateFlow<Map<String, Int>> = _values

    init {
        viewModelScope.launch {
            settings.changes.collect { _values.value = settings.snapshot() }
        }
    }

    fun setValue(key: String, value: Int) {
        settings.applyValue(key, value)
        Resolve.clear()
        when (key) {
            SettingsKeys.NOTIFY_ALL -> viewModelScope.launch(Dispatchers.IO) {
                account.saveNotifyPref(all = value != 0)
            }
            SettingsKeys.NOTIFY_REPLIES -> viewModelScope.launch(Dispatchers.IO) {
                account.saveNotifyPref(replies = value != 0)
            }
            SettingsKeys.NOTIFY_MENTIONS -> viewModelScope.launch(Dispatchers.IO) {
                account.saveNotifyPref(mentions = value != 0)
            }
            SettingsKeys.NOTIFY_RELEASES -> push.setReleasesTopic(value != 0)
            SettingsKeys.APP_LANG -> {
                dev.phantomwatch.data.DetailCache.clear()
                dev.phantomwatch.core.AppLocale.reload?.invoke()
            }
        }
    }
}
