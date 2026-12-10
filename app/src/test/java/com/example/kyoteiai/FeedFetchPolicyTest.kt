package com.example.kyoteiai

import com.example.kyoteiai.ui.FEED_STALE_MIN
import com.example.kyoteiai.ui.needFeedRefresh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-10 v2.14（B15）裏から戻ったときに予想を取り直すかの判定（needFeedRefresh）を固定する試験
 */
class FeedFetchPolicyTest {

    // 基準の時刻（値そのものに意味はない）
    private val now = 1_765_000_000_000L
    private fun minutesAgo(m: Long) = now - m * 60_000L

    @Test fun しきい値は10分() {
        assertEquals(10L, FEED_STALE_MIN)
    }

    @Test fun 九分前なら取り直さない() {
        assertFalse(needFeedRefresh(minutesAgo(9), now))
    }

    @Test fun 十一分前なら取り直す() {
        assertTrue(needFeedRefresh(minutesAgo(11), now))
    }

    @Test fun ちょうど十分前なら取り直す() {
        assertTrue(needFeedRefresh(minutesAgo(10), now))
    }

    @Test fun 未取得なら取り直す() {
        assertTrue(needFeedRefresh(null, now))
        assertTrue(needFeedRefresh(0L, now))
    }

    @Test fun 時計が戻ったら取り直す() {
        // 記録した時刻が今より未来＝端末の時計が巻き戻された
        assertTrue(needFeedRefresh(now + 5 * 60_000L, now))
    }
}
