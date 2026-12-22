package dev.phantomwatch.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.phantomwatch.social.InboxItem
import dev.phantomwatch.social.SocialRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class InboxViewModel(private val social: SocialRepository) : ViewModel() {
    var items by mutableStateOf<List<InboxItem>?>(null)
        private set

    init {
        viewModelScope.launch {
            items = withContext(Dispatchers.IO) { social.fetchNotifications() }
        }
    }

    fun markAllRead() {
        items = items?.map { it.copy(read = true) }
        viewModelScope.launch(Dispatchers.IO) { social.markAllNotificationsRead() }
    }

    fun markRead(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { social.markNotificationRead(id) }
    }

    fun ago(at: Long): String = social.ago(at)

    fun imageUrl(path: String): String = social.imageUrl(path)
}
