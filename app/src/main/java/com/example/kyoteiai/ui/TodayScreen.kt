package com.example.kyoteiai.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.kyoteiai.data.Feed
import com.example.kyoteiai.data.OddsLogStore
import com.example.kyoteiai.data.PickLogRepository
import com.example.kyoteiai.data.RacePred
import com.example.kyoteiai.data.RunLogStore
import com.example.kyoteiai.data.TimeUtil
import com.example.kyoteiai.ui.kit.DelayedLoading
import com.example.kyoteiai.ui.kit.Fmt
import com.example.kyoteiai.ui.kit.StatusNotice
import com.example.kyoteiai.ui.kit.HeroStat
import com.example.kyoteiai.ui.kit.InfoToggle
import com.example.kyoteiai.ui.kit.Panel
import com.example.kyoteiai.ui.kit.PanelShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 今日タブの並べ替え方法 */
private enum class SortMode(val label: String) {
    DEADLINE("締切順"),      // 締切時刻の早い順（既定）
    PROB("確信度順"),        // 本命の1着確率が高い順
    CPRIME("◎C'優先")        // C'成立レースを上に（その中は締切順）
}

/**
 * 「今日」タブ：本日のレースを一覧表示する。
 *
 * - 上部に「狙い目のみ」トグル（is_hot でフィルタ）とソート切替チップ。
 * - 並べ替えは 締切順／確信度順／◎C'優先 の3種類。
 * - どのソートでも締切を過ぎたレースは末尾へ回す（薄く表示）。
 * - 各行タップでレース詳細へ遷移。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    state: FeedUiState,
    hotOnly: Boolean,
    onHotOnlyChange: (Boolean) -> Unit,
    onRaceClick: (RacePred) -> Unit,
    onRetry: () -> Unit = {},
    // 下に引いたときの取り直し（古さに関係なく取りに行く・2026-12-10 v2.14）
    onRefresh: () -> Unit = {}
) {
    // ── C'成立レースの集合（picks.json から本日分を読む）──────────
    //  EvPickWorkerが締切前オッズでC'条件（EV≥1.2・確率≥0.2）成立を観測すると
    //  picks.json に記録される。それをここで読み、一覧に「◎C'」バッジを出す。
    //  今日タブを開き直すたびに読み直す（Workerの新しい観測を反映）。
    val context = LocalContext.current
    var cprimeKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    // 並べ替え方法（既定は締切順）
    var sortMode by remember { mutableStateOf(SortMode.DEADLINE) }
    // 画面を開いている間は30秒ごとに読み直す。
    // Workerが締切3分前の再判定で新しく「確定」を記録しても、開きっぱなしの画面に
    // ◎C'マークが反映されない問題への対策（ローカルファイル読込なので負荷はほぼゼロ。
    // 画面を離れるとこのループは自動で止まる）
    LaunchedEffect(state.feed?.date) {
        val date = state.feed?.date ?: return@LaunchedEffect
        while (true) {
            cprimeKeys = withContext(Dispatchers.IO) {
                PickLogRepository.load(context)
                    .filter { it.date == date }
                    .map { "${it.stadium}-${it.raceNo}" }
                    .toSet()
            }
            kotlinx.coroutines.delay(30_000)
        }
    }

    // ── 収集ヘルス（run_log.json / odds_log.json の読み手）─────────────
    //  これまでこの2つのファイルは「書く一方」で、収集が止まっていても
    //  端末の画面からは分からなかった（データは残っているのに読み手が居なかった）。
    //  60秒ごとに読み直す（ローカルファイルのみ・ネット不使用）。
    //  記録するのは Worker＝このプロセスの外なので、画面側から定期的に
    //  読み直さないと表示だけ古いままになる（feedback_stateflow_out_of_band_reload）。
    var healthText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            healthText = withContext(Dispatchers.IO) {
                val s = RunLogStore.todayStats(context)
                val total = OddsLogStore.count(context)
                "今日: 実行${s.runs}回・予約${s.scheduled}・記録${s.snapOk}・失敗${s.snapFail}" +
                    (if (s.lastAt != null) "・最終${s.lastAt}" else "・未実行") +
                    "（累計${total}件）"
            }
            kotlinx.coroutines.delay(60_000)
        }
    }

    // 今日の日付（予想が今日のものかの判定に使う。知らせの判定 feedNotice と同じ値を渡す）。
    //  状態として持ち、日付が変わったら付け直す（ただの計算だと、開きっぱなしで0時をまたいでも
    //  描き直されるまで昨日のまま＝昨日の予想の件数が「本日の狙い目」に出続けた・2026-11-11 コード点検）
    val today by produceState(java.time.LocalDate.now().toString()) {
        while (true) {
            val now = java.time.LocalDateTime.now()
            val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay()
            kotlinx.coroutines.delay(java.time.Duration.between(now, nextMidnight).toMillis() + 1_000)
            value = java.time.LocalDate.now().toString()
        }
    }
    // 表示中の予想が今日のものか（違えば主役の件数を出さない）
    val isTodayFeed = state.feed?.date == today
    // 上に出す知らせ（取得の失敗・今日の予想が無い。2026-11-11 APP_RULES H1）
    val notice = feedNotice(state.feed?.date, state.fromRemote, state.loading, today, state.lastAttemptFailed)

    // 2026-12-10 v2.14（C5）：画面を下に引いて予想を取り直す（UI_REFERENCE 39章の14・標準の PullToRefreshBox）。
    // 11-29 に13本へ入れた型と同じ（見本 SectorHeatmap・RainAlert）。上から降りる輪は「引いたとき」だけ出す
    // （起動時・裏から戻ったときの自動取得は従来どおり DelayedLoading の印だけ）。取得中に引いても二重に取らない
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(state.loading) { if (!state.loading) pulled = false }
    PullToRefreshBox(
        isRefreshing = pulled && state.loading,
        onRefresh = { if (!state.loading) { pulled = true; onRefresh() } },
        modifier = Modifier.fillMaxSize()
    ) {
    Column(modifier = Modifier.fillMaxSize()) {

        // ── 取得の失敗の知らせ（2026-11-11 UiKit 6章 StatusNotice）──────────
        //  以前は通信できないとアプリに入っている7月の見本に黙って切り替わり、一覧の上に赤い1文が出るだけで
        //  取り直す手段が無かった（アプリを閉じて開き直すしかなかった）。データのすぐ上に知らせと「再試行」を出す
        notice?.let { n ->
            // 再試行は太字＋枠線の丸いボタン（2026-11-11 v2.11 で試し利用者決定→原本の StatusNotice に入った）
            StatusNotice(
                title = n.title,
                detail = n.detail,
                tone = n.tone,
                actionLabel = n.actionLabel,
                onAction = if (n.actionLabel != null) onRetry else null,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)
            )
        }

        // ── 主役：本日の狙い目の件数（2026-10-23 表示の決まり UiKit）──────
        //  以前は先頭に開発者向けの収集集計が1行で出ていた。画面を開いて最初に
        //  知りたいのは「今日の狙い目が何件あるか」なので、それを HeroStat にする
        //  2026-11-11：今日の予想でないとき（見本・古い予想）は件数を出さない。7月の見本の件数が
        //  「本日の狙い目」として出ていた
        Panel(
            emphasized = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // 空の「—」は原本の HeroStat が控えめに描く（2026-11-11 v2.11 で試し利用者決定・APP_RULES H8）。
            // 空にする理由は上の知らせが言う（見本・古い予想・明日の予想・何も取れない）。初めての読み込み中は印が言う
            HeroStat(
                label = "本日の狙い目",
                value = if (isTodayFeed) state.feed?.hotCount?.toString() ?: Fmt.EMPTY else Fmt.EMPTY,
                unit = if (isTodayFeed) "件" else null,
                sub = "AIが高確信と判断したレース",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }

        // ── 「狙い目のみ」トグル行 ───────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "狙い目のみ表示",
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Switch(checked = hotOnly, onCheckedChange = onHotOnlyChange)
        }

        // ── 収集の状況（ふだんは畳む）────────────────────────────
        //  今日の収集が生きているかを確かめる開発者向けの集計。
        //  実行0回・記録0件が続いていたら、その日の締切前オッズは失われつつある。
        //  中身と60秒ごとの読み直しは従来どおり（表示場所だけ InfoToggle へ移した）
        healthText?.let { text ->
            InfoToggle(
                title = "収集の状況",
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                Text(
                    text = NoBreak.numbers(text),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }
        }

        when {
            // 予想がまだ無い：読み込みの印は1秒続いたときだけ、画面に1か所（2026-11-11 APP_RULES H3）。
            //  取れなかったときは上の知らせが伝えるので、ここには何も出さない
            //  ※予想があれば取り直し中でも一覧を出したままにする（以前は読み込み中なら一覧ごと回転の印に替えていた）
            state.feed == null -> {
                // 予想が無くても下に引いて取り直せるよう、スクロールできる一覧（1行だけ）にする（v2.14）。
                // 行の高さは fillParentMaxSize で画面いっぱいにし、読み込みの印は従来どおり真ん中に出す
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item {
                        Box(
                            modifier = Modifier.fillParentMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            DelayedLoading(loading = state.loading) {
                                CircularProgressIndicator()
                            }
                        }
                    }
                }
            }
            // 一覧表示
            else -> {
                // 取得に失敗すると assets のサンプル(2026-07-08固定)にフォールバックする。
                // サンプルも正常にパースされて feed != null になるため、以前は17日前の
                // 固定データが「本日のレース」として無警告で表示されていた。
                // 締切判定は時刻しか見ない（日付を見ない）ので見た目では気づけない。
                // 自動通知側は feed.date != today で弾いているが、手動で開くこの画面だけが
                // 素通りしていたため、日付が今日でなければ必ず警告を出す。
                // 2026-11-11：その警告は一覧の上の赤い1文から、画面上の知らせ（StatusNotice・再試行つき）へ移した
                // C'成立があるときだけ凡例を出す（普段は場所を取らない）
                if (cprimeKeys.isNotEmpty()) {
                    Text(
                        text = "◎C' = 締切前オッズで買い条件成立（EV≥1.2・確率≥0.2、本日${cprimeKeys.size}レース）",
                        // 凡例は補足色の12sp（2026-10-23 UiKit。緑の直書きをやめた）
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
                // ── ソート切替チップ（締切順／確信度順／◎C'優先）──
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SortMode.entries.forEach { mode ->
                        FilterChip(
                            selected = sortMode == mode,
                            onClick = { sortMode = mode },
                            label = { Text(mode.label) }
                        )
                    }
                }
                RaceList(
                    feed = state.feed,
                    hotOnly = hotOnly,
                    cprimeKeys = cprimeKeys,
                    sortMode = sortMode,
                    onRaceClick = onRaceClick
                )
            }
        }
    }
    } // PullToRefreshBox の終わり
}

/** レース一覧本体（締切済みはどのソートでも末尾）。cprimeKeys = C'成立レースの "場-R" 集合 */
@Composable
private fun RaceList(
    feed: Feed,
    hotOnly: Boolean,
    cprimeKeys: Set<String>,
    sortMode: SortMode,
    onRaceClick: (RacePred) -> Unit
) {
    // フィルタ（狙い目のみ）
    val filtered = if (hotOnly) feed.races.filter { it.isHot } else feed.races

    // 並べ替え：どのソートでも「まだ締切前」を先、「締切済み」を後ろに固定し、
    // その中を選択されたソートキーで並べる
    val now = System.currentTimeMillis()
    val base = compareBy<RacePred> { TimeUtil.isPast(it.deadline, now) }
    val sorted = when (sortMode) {
        // 締切時刻の早い順（既定）
        SortMode.DEADLINE -> filtered.sortedWith(base.thenBy { it.deadline })
        // 本命の1着確率が高い順（同率は締切順）
        SortMode.PROB -> filtered.sortedWith(
            base.thenByDescending { it.topProb }.thenBy { it.deadline }
        )
        // C'成立レースを最上位に（締切済みでも上。C'は締切直前に成立するため
        // 「締切済みは末尾」を優先するとC'が全部下に沈んでしまう）。
        // C'内・非C'内はそれぞれ「締切前→締切済み」→締切順で並べる
        SortMode.CPRIME -> filtered.sortedWith(
            compareByDescending<RacePred> { cprimeKeys.contains("${it.stadium}-${it.raceNo}") }
                .thenBy { TimeUtil.isPast(it.deadline, now) }
                .thenBy { it.deadline }
        )
    }

    if (sorted.isEmpty()) {
        // 0件でも下に引いて取り直せるよう、スクロールできる一覧（1行だけ）にする（v2.14）
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            item {
                Box(
                    modifier = Modifier.fillParentMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (hotOnly) "狙い目レースはありません" else "レースがありません",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = 16.dp, vertical = 8.dp
        )
    ) {
        items(sorted) { race ->
            RaceRow(
                race = race,
                past = TimeUtil.isPast(race.deadline, now),
                cprime = cprimeKeys.contains("${race.stadium}-${race.raceNo}"),
                onClick = { onRaceClick(race) }
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

/**
 * レース1行のカード。
 * 左：場名 R番号・締切時刻・本命名／右：確信度バッジ。
 * 締切済みは全体を薄く表示（feedback_compose_last_checked_pattern の考え方）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RaceRow(
    race: RacePred,
    past: Boolean,
    cprime: Boolean,
    onClick: () -> Unit
) {
    // 締切済みは薄く、狙い目は薄い primary の地（primaryContainer）で示す
    val alpha = if (past) 0.5f else 1f
    // 2026-10-23 表示の決まり UiKit：影のある Card をやめ、Panel と同じ面（角丸 PanelShape・地は surface）にする。
    // 狙い目（買いの合図）だけ primaryContainer の地にする（Panel は地の色を選べないので Surface で同じ形を作る）
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = PanelShape,
        color = if (race.isHot && !past)
            MaterialTheme.colorScheme.primaryContainer
        else
            MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 艇番（本命）＋テキスト
            LaneSquare(lane = race.topLane)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                // 2026-12-22 v2.17：場名とR番号が「…」になって読めなかった（文字1.0倍でも）。
                //  入らないときは締切を次の行へ送る。本命の選手名も省略せず次の行へ送る
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${race.stadiumName} ${race.raceNo}R",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    // 締切済みは危険ではないので赤にしない（2026-10-23 UiKit：赤は危険だけ）。
                    // 行全体と同じく薄くして「もう終わった」ことを示す
                    Text(
                        text = if (past) "締切済み ${race.deadline}" else "締切 ${race.deadline}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("本命 ${race.topLane}号艇", race.topName).forEach { part ->
                        Text(
                            text = part,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            // 右の札は縦に積む（2026-12-22 v2.17：横に並べると左の文字の幅が足りなくなる）
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // ◎C'バッジ（締切前オッズで買い条件が成立したレース）。
                // 2026-10-23 UiKit：隣の確信度◎（primary の塗り）と色で見分けられなかったため、
                // primary の枠線だけの札にして「形」で区別する
                if (cprime) {
                    Text(
                        text = "◎C'",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        modifier = Modifier
                            .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                // 確信度バッジ
                ConfidenceBadge(topProb = race.topProb)
            }
        }
    }
}
