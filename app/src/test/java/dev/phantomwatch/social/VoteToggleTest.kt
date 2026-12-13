package dev.phantomwatch.social

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test

class VoteToggleTest {
    private val none = Social.Stats(likes = 4, dislikes = 2)

    @Test
    fun pickingAReactionCountsAsALike() {
        assertEquals(
            Social.Stats(
                likes = 5, dislikes = 2, mine = 5,
                reactions = listOf(5), reactionCounts = mapOf(5 to 1),
            ),
            none.toggled(Social.reactionValue(3)),
        )
    }

    @Test
    fun tappingTheSameReactionClearsIt() {
        val picked = none.toggled(Social.reactionValue(0))
        assertEquals(none, picked.toggled(Social.reactionValue(0)))
    }

    @Test
    fun anotherReactionReplacesWithoutDoubleCounting() {
        val first = none.toggled(Social.reactionValue(0))
        assertEquals(
            Social.Stats(
                likes = 5, dislikes = 2, mine = 4,
                reactions = listOf(4), reactionCounts = mapOf(4 to 1),
            ),
            first.toggled(Social.reactionValue(2)),
        )
    }

    @Test
    fun reactionCountsMoveOnSwapAndClear() {
        val start = Social.Stats(
            likes = 10, mine = 3,
            reactions = listOf(3, 5), reactionCounts = mapOf(3 to 2, 5 to 1),
        )
        val swapped = start.toggled(5)
        assertEquals(mapOf(3 to 1, 5 to 2), swapped.reactionCounts)
        assertEquals(listOf(5, 3), swapped.reactions)
        assertEquals(3, swapped.reactionTotal)
        val cleared = swapped.toggled(5)
        assertEquals(mapOf(3 to 1, 5 to 1), cleared.reactionCounts)
        assertEquals(listOf(3, 5), cleared.reactions)
        assertEquals(9, cleared.likes)
        assertEquals(0, cleared.mine)
    }

    @Test
    fun dislikeClearsOwnReactionCount() {
        val start = Social.Stats(
            likes = 10, mine = 3,
            reactions = listOf(3), reactionCounts = mapOf(3 to 2),
        )
        val disliked = start.toggled(Social.DISLIKE)
        assertEquals(mapOf(3 to 1), disliked.reactionCounts)
        assertEquals(9, disliked.likes)
        assertEquals(1, disliked.dislikes)
    }

    @Test
    fun dislikeAndReactionSwapBuckets() {
        val disliked = none.toggled(Social.DISLIKE)
        assertEquals(
            Social.Stats(
                likes = 5, dislikes = 2, mine = 3,
                reactions = listOf(3), reactionCounts = mapOf(3 to 1),
            ),
            disliked.toggled(Social.reactionValue(1)),
        )
        assertEquals(Social.Stats(4, 3, -1), none.toggled(Social.reactionValue(1)).toggled(Social.DISLIKE))
    }

    @Test
    fun plainLikeIsItsOwnSelection() {
        assertEquals(Social.Stats(5, 2, Social.LIKE), none.toggled(Social.LIKE))
        assertEquals(none, none.toggled(Social.LIKE).toggled(Social.LIKE))
    }

    @Test
    fun reactionValuesStayInsideTheDatabaseRange() {
        assertEquals(2, Social.REACTION)
        assertEquals(8, Social.reactionValue(6))
    }

    @Test
    fun statsJsonRoundTripsCounts() {
        val s = Social.Stats(
            likes = 10, dislikes = 1, mine = 5, comments = 42,
            reactions = listOf(5, 3), reactionCounts = mapOf(5 to 7, 3 to 2),
        )
        assertEquals(s, StatsCodec.fromJson(StatsCodec.toJson(s)))
        assertEquals(null, StatsCodec.fromJson("not json"))
    }

    @Test
    fun reactorsJsonRoundTrips() {
        val rows = listOf(
            Social.Reactor("u1", "You", 5),
            Social.Reactor("u2", "Alex Rivera", 3, "vampire"),
        )
        assertEquals(rows, StatsCodec.reactorsFromJson(StatsCodec.reactorsToJson(rows)))
        assertEquals(null, StatsCodec.reactorsFromJson("not json"))
        assertEquals(100, StatsCodec.reactorsFromJson(
            StatsCodec.reactorsToJson(List(150) { Social.Reactor("u$it", "N$it", 2) }),
        )?.size)
    }

    @Test
    fun pageJsonRoundTrips() {
        val page = Social.Page(
            listOf(
                Social.Comment(
                    id = 7, body = "Hey", at = 123L, author = "Alex", parent = 0,
                    mine = true, likes = 2, reaction = 3, avatar = "vampire",
                    image = "x/y.jpg", edited = true, developer = true,
                    reactions = listOf(3, 5), handle = "alex",
                ),
                Social.Comment(id = 8, body = "Yo", at = 124L, author = "Sam", parent = 7),
            ),
            2,
        )
        assertEquals(page, StatsCodec.pageFromJson(StatsCodec.pageToJson(page)))
        assertEquals(null, StatsCodec.pageFromJson("not json"))
    }

    @Test
    fun parseCountsDropsOutOfRangeAndZeroRows() {
        val counts = StatsCodec.parseReactionCounts(
            JSONArray("""[{"v":5,"n":2},{"v":3,"n":2},{"v":9,"n":7},{"v":2,"n":0}]"""),
        )
        assertEquals(mapOf(5 to 2, 3 to 2), counts)
        assertEquals(listOf(3, 5), StatsCodec.topReactions(counts))
        assertEquals(listOf(3 to 2, 5 to 2), StatsCodec.sortedReactionCounts(counts))
        assertEquals(emptyMap<Int, Int>(), StatsCodec.parseReactionCounts(null))
    }
}
