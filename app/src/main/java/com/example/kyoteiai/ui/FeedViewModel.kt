package com.example.kyoteiai.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.kyoteiai.data.Feed
import com.example.kyoteiai.data.FeedRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 予想フィードのUI状態を管理する ViewModel。
 *
 * StateFlow で状態を保持し、Compose 側が collectAsState() で購読する（ViewModelパターン）。
 * データ取得は FeedRepository（coroutine, Dispatchers.IO）に委譲する。
 */
class FeedViewModel(app: Application) : AndroidViewModel(app) {

    // 画面が参照する読み取り専用の状態
    private val _uiState = MutableStateFlow(FeedUiState())
    val uiState: StateFlow<FeedUiState> = _uiState.asStateFlow()

    // 取得中の仕事（二重に走らせないため）
    private var loadJob: Job? = null

    // 最後に取得を試みた端末時刻（ミリ秒）。null＝まだ一度も試みていない。
    //  2026-12-10 v2.14：裏から戻ったときの「古ければ取り直す」（refreshIfStale）の判定に使う。
    //  成功・失敗を問わず試みた時刻で測る（通信できない間に戻るたびに取りに行かないため）
    private var lastAttemptMs: Long? = null

    init {
        // 起動時に一度読み込む
        load()
    }

    /**
     * フィードを（再）読み込む。起動時・今日タブの知らせの「再試行」・下に引いて更新・
     * 裏から戻ったとき（refreshIfStale で古いと判定したときだけ）から呼ぶ。
     * 2026-11-11：取得中は前の予想を消さない（loading だけ立てる）。取り直しに失敗したら
     * 前にネットから取れていた予想を残す（mergeFeedResult）。取得中に押されても二重に走らせない
     */
    fun load() {
        if (loadJob?.isActive == true) return
        // 取りに行き始めた時刻を記録（起動直後の ON_RESUME で二重に取りに行かないよう、始めた時点で付ける）
        lastAttemptMs = System.currentTimeMillis()
        _uiState.value = _uiState.value.copy(loading = true)
        loadJob = viewModelScope.launch {
            val result = FeedRepository.load(getApplication())
            _uiState.value = mergeFeedResult(_uiState.value, result.feed, result.fromRemote)
        }
    }

    /**
     * 裏から戻ったとき（画面の ON_RESUME）に呼ぶ。2026-12-10 v2.14（B15）。
     * 最後に取得を試みてから FEED_STALE_MIN 分以上たっていれば取り直す。取得中は何もしない。
     * 以前は開いたときの1回だけで、裏から戻っても古い予想のままだった
     */
    fun refreshIfStale() {
        if (loadJob?.isActive == true) return
        if (needFeedRefresh(lastAttemptMs, System.currentTimeMillis())) load()
    }
}

/** 裏から戻ったときに取り直す古さ（分）。判定は needFeedRefresh の1か所だけがこれを見る */
const val FEED_STALE_MIN = 10L

/**
 * 裏から戻ったときに予想を取り直すべきか（純粋な計算だけ・単体試験 FeedFetchPolicyTest で固定）。
 * 見本：SectorHeatmap の FetchPolicy.needAppRefresh。
 * @param lastAttemptMs 最後に取得を試みた端末時刻（未取得なら null か 0 以下）
 * @param nowMs いまの端末時刻
 * @return 未取得・FEED_STALE_MIN 分以上前・時刻が未来（端末の時計が巻き戻った）なら true
 */
fun needFeedRefresh(lastAttemptMs: Long?, nowMs: Long): Boolean {
    if (lastAttemptMs == null || lastAttemptMs <= 0L) return true
    // 端末の時計が巻き戻された（記録が未来にある）ときも取り直す
    if (lastAttemptMs > nowMs) return true
    return (nowMs - lastAttemptMs) / 60_000L >= FEED_STALE_MIN
}

/**
 * フィード画面の状態。
 * loading=読み込み中 / feed=取得できた予想 / fromRemote=リモート取得成功か（false＝アプリに入っている見本）
 * 2026-11-11：エラー文（errorMessage）は持たない。画面の知らせは feedNotice が状態から作る
 */
data class FeedUiState(
    val loading: Boolean = true,
    val feed: Feed? = null,
    val fromRemote: Boolean = false,
    // 直前の取り直しが失敗して、前の予想を残したか（知らせの文を分けるため・2026-11-11）
    val lastAttemptFailed: Boolean = false,
)
