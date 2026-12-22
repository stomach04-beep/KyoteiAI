package com.example.kyoteiai.pcscreen

import android.content.Context
import com.example.kyoteiai.data.FeedRepository
import com.example.kyoteiai.data.OddsRepository
import com.example.kyoteiai.data.ResultRepository
import com.example.kyoteiai.data.TimeUtil
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED

// 画面試験用の差し替え。通信の入口を丸ごと置き換えるので、Gist も公式サイトも叩かない。
// suspend 関数は JVM では最後に Continuation が付く形になる（値をそのまま返せば、すぐ終わった扱い）

/** 予想フィードの入口。null を入れると「取得が終わらない」状態になる */
@Implements(value = FeedRepository::class, isInAndroidSdk = false)
class FakeFeedRepo {
    @Implementation
    fun load(context: Context, c: Continuation<*>): Any = result ?: COROUTINE_SUSPENDED

    companion object {
        var result: FeedRepository.Result? = null
    }
}

/** 着順の入口。表に無いレースは「結果待ち」（null） */
@Implements(value = ResultRepository::class, isInAndroidSdk = false)
class FakeResultRepo {
    @Implementation
    fun fetchResult(stadium: String, raceNo: Int, dateYmd: String, c: Continuation<*>): Any? =
        if ("$stadium-$raceNo" in hang) COROUTINE_SUSPENDED else results["$stadium-$raceNo"]

    companion object {
        var results: Map<String, ResultRepository.RaceResult> = emptyMap()
        var hang: Set<String> = emptySet()
    }
}

/** オッズの入口。null を入れると「取得中」のまま */
@Implements(value = OddsRepository::class, isInAndroidSdk = false)
class FakeOddsRepo {
    @Implementation
    fun fetchOdds(stadium: String, raceNo: Int, dateYmd: String, c: Continuation<*>): Any = result ?: COROUTINE_SUSPENDED

    companion object {
        var result: OddsRepository.OddsFetchResult? = null
    }
}

/** 「締切済みか」を流す時刻で変えない（締切が 12:00 より前の見本を締切済みにする） */
@Implements(value = TimeUtil::class, isInAndroidSdk = false)
class FixedPast {
    @Implementation
    fun isPast(deadline: String, nowMillis: Long): Boolean = deadline < "12:00"
}
