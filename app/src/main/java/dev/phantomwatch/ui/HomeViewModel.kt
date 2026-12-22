package dev.phantomwatch.ui

import androidx.lifecycle.ViewModel
import dev.phantomwatch.data.DownloadsRepository
import dev.phantomwatch.data.Recent
import dev.phantomwatch.data.ResumeRepository
import kotlinx.coroutines.flow.StateFlow

internal class HomeViewModel(
    private val resume: ResumeRepository,
    private val downloads: DownloadsRepository,
) : ViewModel() {
    val recentVersion: StateFlow<Int> = resume.version
    val downloadsVersion: StateFlow<Int> = downloads.version

    fun recent(): List<Recent> = resume.recent()

    fun removeRecent(r: Recent) = resume.remove(r.kind, r.id, r.season, r.episode)

    fun restoreRecent(list: List<Recent>) = resume.restore(list)

    fun clearHistory() = resume.clear()

    fun downloads(): List<Recent> {
        downloads.importPhantomDownloads()
        return downloads.all()
    }

    fun removeDownload(id: String) = downloads.remove(id)

    fun restoreDownload(r: Recent, at: Int) = downloads.restoreAt(r, at)
}
