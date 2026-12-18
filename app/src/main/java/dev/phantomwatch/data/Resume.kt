package dev.phantomwatch.data

object Resume {
    internal fun shouldClear(positionMs: Long, durationMs: Long): Boolean =
        ResumePolicy.shouldClear(positionMs, durationMs)

    internal fun startAt(positionMs: Long, durationMs: Long): Long =
        ResumePolicy.startAt(positionMs, durationMs)

    internal fun mergeRecent(list: List<Recent>, entry: Recent): List<Recent> =
        ResumePolicy.mergeRecent(list, entry)

    internal fun dropRecent(
        list: List<Recent>,
        kind: String,
        id: String,
        season: String,
        episode: String,
    ): List<Recent> =
        ResumePolicy.dropRecent(list, kind, id, season, episode)

    internal fun decode(raw: String?): List<Recent> =
        ResumePolicy.decodeEntries(raw)
}
