package com.example.kyoteiai.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.kyoteiai.data.EvPolicy
import com.example.kyoteiai.data.NotifLogRepository
import com.example.kyoteiai.data.NotifRecord
import com.example.kyoteiai.data.PickRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.kyoteiai.ui.kit.Fmt
import com.example.kyoteiai.ui.kit.HeroStat
import com.example.kyoteiai.ui.kit.InfoToggle
import com.example.kyoteiai.ui.kit.Panel
import com.example.kyoteiai.ui.kit.Sem
import com.example.kyoteiai.ui.kit.Tone
import com.example.kyoteiai.ui.kit.ToneChip
import com.example.kyoteiai.ui.kit.num

/**
 * 「結果」タブ：締切を過ぎたレースの実際の着順と、AI本命が的中したかを表示する。
 *
 * - 上部に本日サマリ（的中 X / Y レース・的中率）。
 * - 各行：場名R・AI本命・実際の着順(1-2-3)・的中/不的中/結果待ちバッジ。
 * - 更新ボタンで再取得（取得済みはキャッシュ利用、未確定のみ再挑戦）。
 *
 * 実際のネットワーク取得・キャッシュ・判定は ResultViewModel が担う。
 * 本コンポーザブルは受け取った状態を描画するだけ（表示専用）。
 */
@Composable
fun ResultScreen(
    state: ResultUiState,
    feedLoaded: Boolean,
    onRefresh: () -> Unit
) {
    // 収支（実戦/C'仮想/A参考＋ステージ判定）のViewModel。
    // タブを開いたとき（初回コンポーズ時）に未突合分の結果突合→集計を1回走らせる
    val ledgerVm: LedgerViewModel = viewModel()
    val ledgerState by ledgerVm.uiState.collectAsState()
    LaunchedEffect(Unit) { ledgerVm.refresh() }

    Column(modifier = Modifier.fillMaxSize()) {

        // ── 本日サマリ + 更新ボタン ───────────────────────────────
        SummaryHeader(
            hitCount = state.hitCount,
            decidedCount = state.decidedCount,
            lastUpdated = state.lastUpdated,
            loading = state.loading,
            processedCount = state.processedCount,
            totalCount = state.totalCount,
            onRefresh = onRefresh
        )

        // ── 収支・履歴・通知ログ・レース結果を「1本のスクロール」に載せる ──
        //  以前は収支/履歴を固定領域に置いていたため、履歴を開くと画面に収まらず
        //  下が見えない・スワイプできない問題があった。LazyColumnのヘッダー項目に
        //  して全体が一緒にスクロールするよう修正
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = 16.dp, vertical = 8.dp
            )
        ) {
            item { LedgerSection(ledger = ledgerState, resultRows = state.rows) }
            item { HistorySection(history = ledgerState.history) }
            item { NotificationLogSection() }
            item { Spacer(modifier = Modifier.height(4.dp)) }

            when {
                // フィード自体がまだ無い（今日タブが未取得）
                !feedLoaded -> item {
                    CenterHint("予想データがありません。先に「今日」タブを開いてください")
                }
                // 取得中（かつ表示できる行がまだ無い）
                //  2026-11-11：印は1秒続いたときだけ出す（APP_RULES H3。短い取得でちらっと出て消えるのをなくす）
                state.loading && state.rows.isEmpty() -> item {
                    com.example.kyoteiai.ui.kit.DelayedLoading(loading = true) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }
                // 締切超過レースがまだ無い（本日これから）
                state.rows.isEmpty() -> item {
                    CenterHint("まだ終了したレースがありません")
                }
                // 一覧表示
                else -> items(state.rows) { row ->
                    ResultRowCard(row = row)
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

/** スクロール内に出す薄いヒント文（空状態用） */
@Composable
private fun CenterHint(message: String) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * 収支セクション。実戦・C'仮想・A参考(今日)の3本を並べ、ステージ判定を添える。
 *
 * - 実戦/C'仮想は累計（ローカル記録ベース、決着済みのみ集計）
 * - A参考(今日)は結果タブの当日行から計算（本命ベタで¥100ずつ買ったと仮定。
 *   単勝払戻が取れた確定レースだけが対象）
 */
@Composable
private fun LedgerSection(ledger: LedgerUiState, resultRows: List<ResultRow>) {
    // A参考(今日): 単勝払戻が取れている確定レースだけで本命ベタを仮想集計
    val aDecided = resultRows.filter { it.result?.payoutWin != null }
    val aInvest = aDecided.size * 100
    val aRefund = aDecided.sumOf { row -> if (row.hit == true) row.result!!.payoutWin!! else 0 }
    val aRate = if (aInvest > 0) aRefund * 100.0 / aInvest else 0.0

    // 2026-10-23 表示の決まり UiKit：影のある Card をやめ Panel（面）にする
    Panel(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)  // 横はLazyColumnのcontentPaddingが持つ
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                // 結果突合の実行中は「突合中…」を添える（この間の数字は暫定値）
                text = "収支（単勝・決着分のみ）" + if (ledger.loading) "　突合中…" else "",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(6.dp))

            // 実戦（累計）
            LedgerLineView(
                label = "実戦",
                detail = "${ledger.real.points}点 的中${ledger.real.hits}" +
                    if (ledger.real.pending > 0) NoBreak.keep("（結果待ち${ledger.real.pending}）") else "",
                ratePercent = ledger.real.ratePercent,
                hasData = ledger.real.points > 0
            )
            // C'仮想（累計）
            LedgerLineView(
                label = "C'仮想",
                detail = "${ledger.virtual.points}点 的中${ledger.virtual.hits}" +
                    if (ledger.virtual.pending > 0) NoBreak.keep("（結果待ち${ledger.virtual.pending}）") else "",
                ratePercent = ledger.virtual.ratePercent,
                hasData = ledger.virtual.points > 0
            )
            // 判定対象のみ（S1昇格判定に数える標本だけ）。
            //  C'仮想には「参考」の◎や締切から離れた記録も混ざっており、
            //  その数字で昇格を判断すると前提が崩れる。必ず別の行として並べる
            LedgerLineView(
                label = "判定対象",
                detail = "${ledger.judge.points}点 的中${ledger.judge.hits}" +
                    if (ledger.judge.pending > 0) NoBreak.keep("（結果待ち${ledger.judge.pending}）") else "",
                ratePercent = ledger.judge.ratePercent,
                hasData = ledger.judge.points > 0
            )
            // A参考（今日のみ）
            LedgerLineView(
                label = "A参考(今日)",
                detail = "${aDecided.size}点 本命ベタ仮定",
                ratePercent = aRate,
                hasData = aDecided.isNotEmpty()
            )

            // 「判定対象」の読み方と、判定に必要な情報を持たない記録の件数。
            //  数字が小さい理由を画面だけで説明できるようにする（黙って除外しない）
            // ステージ判定（購入方針 第2部の基準を機械適用した文言）
            if (ledger.stageText.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = ledger.stageText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 「判定対象」の読み方は内部用語の解説なので、ふだんは畳む（2026-10-23 UiKit）。
            //  文言・件数は従来どおり（黙って除外しない方針はそのまま、開けば読める）
            InfoToggle(title = "「判定対象」の読み方") {
                Text(
                    text = "判定対象＝${EvPolicy.JUDGE_PROTOCOL_START}以降・締切${EvPolicy.JUDGE_MINS_MAX}分前以内・" +
                        "C'≦${EvPolicy.REGISTERED_ODDS_CAP.toInt()}倍・昼（〜${EvPolicy.REGISTERED_NIGHT_HOUR}時）の記録だけ。" +
                        "S1昇格判定はこの行だけで行う（PC側の集計と同じ条件）。" +
                        if (ledger.judgeShortage > 0)
                            "\n※ うち${ledger.judgeShortage}件は締切までの分数を記録していない古い記録のため" +
                                "「対象外・データ不足」として除外しています（今後の記録から判定可能）。"
                        else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * 損益（円）の色の段階を決める唯一の判定。
 * 2026-10-25 APP_RULES.md B3：＋＝赤・−＝青・0円＝灰（向きは UiKit の Sem.signTone の1か所で決める）。
 * 以前は 0円を含むプラスが緑・マイナスが赤だった
 */
private fun profitTone(yen: Int): Tone = Sem.signTone(yen.toDouble())

/** 回収率の損益分岐（%）。これを超えたら＋の色にする（手直し前の「100%以上＝色付き」の条件は残す） */
private const val BREAK_EVEN_RATE = 100.0

/**
 * 収支1行の表示。「ラベル 詳細 … 回収率XX%」。
 * 2026-10-25 APP_RULES.md B3：100%以上の色を緑から＋の赤に（100.0%ちょうどは損益0なので灰）。100%未満は今の色のまま
 */
@Composable
private fun LedgerLineView(label: String, detail: String, ratePercent: Double, hasData: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            // 文字を大きくしても「A参考(今日)」が割れないように、幅も文字の倍率で広げる
            modifier = Modifier.width(86.dp * LocalDensity.current.fontScale)
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (hasData) Fmt.withUnit(ratePercent, 1, "%") else Fmt.EMPTY,
            style = MaterialTheme.typography.titleSmall.num(),
            fontWeight = FontWeight.Bold,
            // 100%以上＝＋の色（損益分岐超え。表示の小数1桁で丸めてから判定）。データなし・100%未満は今の色
            color = if (hasData && ratePercent >= BREAK_EVEN_RATE) Sem.sign(ratePercent - BREAK_EVEN_RATE, 1)
                else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = 1
        )
    }
}

/**
 * EV通知履歴セクション（折りたたみ式・既定は閉じる。feedback_android_history_collapsible）。
 * Workerが観測したC'成立レース（＝EV通知の対象）を新しい順に表示する。
 * 各行: 日付 場R ◎艇番 / EV・確率×オッズ / 的中・外れ・結果待ちバッジ（的中は払戻額つき）。
 */
@Composable
private fun HistorySection(history: List<PickRecord>) {
    var expanded by remember { mutableStateOf(false) }

    // 2026-10-23 UiKit：Card → Panel、見出し行は押せる高さ48dp以上
    Panel(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)  // 横はLazyColumnのcontentPaddingが持つ
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // 見出し行（タップで開閉）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = NoBreak.numbers("◎確定レースの履歴（${history.size}件）"),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    // 2026-12-22 v2.17：1行だと文字1.3倍で件数が「…」になった
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)  // 開閉ラベルを押し出さない
                )
                Text(
                    text = if (expanded) "閉じる ▲" else "開く ▼",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (expanded) {
                Spacer(modifier = Modifier.height(4.dp))
                // この欄の読み方（前提の明記）
                Text(
                    text = "締切直前の再判定で「買い」と確定したレースの記録です。" +
                        "金額は「毎回100円買っていたら」の仮想成績（実際に買ったかは関係ありません）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                if (history.isEmpty()) {
                    Text(
                        text = "まだ記録がありません。締切3分前の再判定で買い条件（EV≥1.2・確率≥0.2）を" +
                            "通過したレースがここに載ります。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    // ── 日ごとにまとめて表示（新しい日が上）────────────────
                    //  各日の見出しに「件数・的中・回収率（¥100仮定）」のまとめを出し、
                    //  行は 的中 → 外れ → 結果待ち の順にソートして確認しやすくする
                    val byDate = history.groupBy { it.date }
                    val dates = byDate.keys.sortedDescending().take(7)  // 直近7日分
                    dates.forEachIndexed { di, date ->
                        if (di > 0) Spacer(modifier = Modifier.height(10.dp))
                        val recs = byDate.getValue(date)
                        DayHistoryBlock(date = date, records = recs)
                    }
                    if (byDate.size > 7) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "※ 直近7日分のみ表示（それ以前も記録は保持）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/**
 * 1日分のC'成立レースのまとめブロック。
 * 見出し = 日付＋その日のまとめ（件数・的中・回収率。¥100仮定・決着分のみ）。
 * 行     = 的中 → 外れ → 結果待ち の順にソート（同グループ内は時刻の新しい順）。
 */
@Composable
private fun DayHistoryBlock(date: String, records: List<PickRecord>) {
    // その日のまとめ（決着分のみ。¥100ずつ買った仮定の損益＝払戻合計−投資額）
    val settled = records.filter { it.settled }
    val hits = settled.count { it.won == true }
    val profit = settled.sumOf { it.refund } - settled.size * 100
    val pending = records.size - settled.size

    // 日付 "2026-07-12" → "7/12"
    val md = date.split("-").let {
        if (it.size == 3) "${it[1].trimStart('0')}/${it[2].trimStart('0')}" else date
    }

    // 見出し行: 日付＋その日の損益（±円）を主役に
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 左の長い文字には weight を付ける（無いと右の損益が幅0で消える。2026-10-23 UiKit）
        Text(
            text = "$md　${records.size}レース" +
                (if (settled.isNotEmpty()) "（的中$hits・外れ${settled.size - hits}" +
                    (if (pending > 0) "・待ち$pending" else "") + "）"
                 else "（全件結果待ち）"),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (settled.isNotEmpty()) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                // 例: +110円 / −390円。2026-10-25 APP_RULES.md B3：プラス赤・マイナス青・0円は灰
                text = Fmt.signedYen(profit.toDouble()),
                style = MaterialTheme.typography.titleSmall.num(),
                fontWeight = FontWeight.Bold,
                color = Sem.fg(profitTone(profit)),
                maxLines = 1
            )
        }
    }
    Spacer(modifier = Modifier.height(4.dp))

    // 行のソート: 的中(0) → 外れ(1) → 結果待ち(2)、同グループ内は時刻の新しい順
    val sorted = records.sortedWith(
        compareBy<PickRecord> {
            when {
                it.settled && it.won == true -> 0
                it.settled -> 1
                else -> 2
            }
        }.thenByDescending { it.observedAt }
    )
    sorted.forEach { p ->
        HistoryRowView(p)
        Spacer(modifier = Modifier.height(6.dp))
    }
}

/**
 * ◎確定履歴の1行。
 * 1行目 = どのレースで何号艇か（＋確定時刻）、
 * 2行目 = なぜ買いだったか（AI確率とオッズのズレ＝期待値）、
 * 右    = 結果を±円で表示（100円買った仮定。的中は +利益、外れは −100円）。
 */
@Composable
private fun HistoryRowView(p: PickRecord) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            // 例: 多摩川4R ◎1号艇（12:59 確定）
            Text(
                text = "${p.stadiumName}${p.raceNo}R ◎${p.lane}号艇（${p.observedAt} 確定）",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            // 例: AIは38%と予想、オッズ12.9倍 → 期待値5.03
            Text(
                text = NoBreak.numbers("AIは%d%%と予想、オッズ%.1f倍 → 期待値%.2f".format(
                    (p.prob * 100).toInt(), p.odds, p.ev
                )),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        // 結果の札（±円）: 的中=+利益（赤）/ 外れ=−100円（青）/ 結果待ち・±0円（灰）。金額は符号つきの「円」にそろえる
        // 2026-10-25 APP_RULES.md B3：＋赤・−青に（以前は的中＝緑・外れ＝赤）。
        // 色は収支と同じ profitTone の1か所で決める
        Spacer(modifier = Modifier.width(8.dp))
        val (label, tone) = when {
            !p.settled -> "結果待ち" to Tone.NORMAL
            p.won == true -> "的中 ${Fmt.signedYen((p.refund - 100).toDouble())}" to profitTone(p.refund - 100)
            else -> "外れ ${Fmt.signedYen(-100.0)}" to profitTone(-100)
        }
        ToneChip(text = label, tone = tone)
    }
}

/**
 * 通知ログ欄（折りたたみ式・既定は閉じる）。
 * アプリが送った通知（候補/確定/見送り/旧確信度）を、送信時の文面のまま
 * 新しい順に一覧表示する。「あの通知なんだったっけ」を後から確認する用途。
 */
@Composable
private fun NotificationLogSection() {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    var logs by remember { mutableStateOf<List<NotifRecord>>(emptyList()) }

    // 開くたびに最新のログを読み直す（ローカルファイルのみ・ネット不使用）
    LaunchedEffect(expanded) {
        if (expanded) {
            logs = withContext(Dispatchers.IO) { NotifLogRepository.load(context) }
        }
    }

    // 2026-10-23 UiKit：Card → Panel、見出し行は押せる高さ48dp以上
    Panel(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // 見出し行（タップで開閉）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "通知ログ（時系列）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)  // 長文でも開閉ラベルを押し出さない
                )
                Text(
                    text = if (expanded) "閉じる ▲" else "開く ▼",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (expanded) {
                Spacer(modifier = Modifier.height(6.dp))
                if (logs.isEmpty()) {
                    Text(
                        text = "まだ通知の記録がありません（この機能の追加後に送られた通知から記録されます）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    // 新しい順に最大100件表示
                    logs.take(100).forEach { log ->
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            Text(
                                text = "${log.time}　${log.title}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = log.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (logs.size > 100) {
                        Text(
                            text = "※ 直近100件のみ表示（最大300件まで保持）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/** 画面中央にメッセージを1つ出す（空状態用） */
@Composable
private fun CenterMessage(message: String) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * 上部の本日サマリ。
 * 「本日の的中 X / Y レース（的中率 Z%）」＋最終取得時刻＋更新ボタン。
 */
@Composable
private fun SummaryHeader(
    hitCount: Int,
    decidedCount: Int,
    lastUpdated: String?,
    loading: Boolean,
    processedCount: Int,
    totalCount: Int,
    onRefresh: () -> Unit
) {
    // 的中率（結果確定レースが0のときは0%扱い）
    val rate = if (decidedCount > 0) (hitCount * 100 / decidedCount) else 0

    // 2026-10-23 表示の決まり UiKit：主役の面（Panel emphasized）＋主役の数字（HeroStat）。
    //  的中数を大きく、分母（確定レース数）を単位に添える
    Panel(
        emphasized = true,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            // 取得中は進捗（m件中n件完了）を優先表示し、固まっていないことを伝える。
            //  取得が終われば的中率＋最終取得時刻に切り替わる。
            val subText = if (loading && totalCount > 0) {
                "取得中 ${totalCount}件中 ${processedCount}件完了" + NoBreak.keep("（的中率 ${rate}%）")
            } else {
                "的中率 ${rate}%" +
                    (if (lastUpdated != null) NoBreak.keep("（最終取得 $lastUpdated）") else "")
            }
            // 2026-12-22 v2.17：更新ボタンと補足を数字の下の段へ。横に3つ並べると文字を大きくしたとき
            //  「本日の的／中」と割れ、最終取得の時刻が「…」で読めなかった。
            //  ラベルは狭いとき「本日の／的中」の切れ目だけで折る
            HeroStat(
                label = NoBreak.keep("本日の") + "\u200B" + NoBreak.keep("的中"),
                value = hitCount.toString(),
                unit = "/ ${decidedCount}レース"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = NoBreak.numbers(subText),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                // 更新ボタン。取得中は押せない形にするだけで、回転の印には替えない（2026-11-11 APP_RULES H3：印は画面に1か所）。
                //  取得中であることは左の「取得中 m件中n件完了」が伝える。以前は押した瞬間にボタンが回転の印に替わっていた
                Button(onClick = onRefresh, enabled = !loading) {
                    Text("更新")
                }
            }
        }
    }
}

/**
 * 結果1行のカード。
 * 左：AI本命の艇番・場名R・本命名／中：実際の着順(1-2-3、1着は艇色付き)／右：的中バッジ。
 * 的中=緑 / 不的中=灰 / 結果待ち=薄いグレー。
 */
@Composable
private fun ResultRowCard(row: ResultRow) {
    val race = row.race
    val result = row.result

    // 2026-10-23 UiKit：影のある Card をやめ Panel（面）にする。
    //  的中かどうかは右の札（HitBadge）だけで示し、カードの地は塗り分けない
    Panel(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // ── 左：AI本命艇番 + テキスト ──
            LaneSquare(lane = race.topLane)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${race.stadiumName} ${race.raceNo}R",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "AI本命 ${race.topLane}号艇 ${race.topName}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // 実際の着順（確定していれば表示）
                if (result != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    ActualOrderRow(
                        first = result.first,
                        second = result.second,
                        third = result.third,
                        payout3t = result.payout3t
                    )
                } else {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "着順は結果待ちです",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            // ── 右：的中バッジ ──
            HitBadge(hit = row.hit)
        }
    }
}

/**
 * 実際の着順を「1着-2着-3着」で表示する行。
 * 1着艇だけ艇色の四角を付けて分かりやすくし、続けて 2着・3着 を数字で示す。
 * 払戻金額が取れていれば末尾に添える。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActualOrderRow(first: Int, second: Int, third: Int, payout3t: Int?) {
    // 2026-12-22 v2.17：払戻が「123,450／円」と割れていた。入らないときは払戻を丸ごと次の行へ送る
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.align(Alignment.CenterVertically),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "着順 ",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // 1着だけ艇色の小さな四角で強調
            SmallLaneChip(lane = first)
            Text(
                text = " - $second - $third",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        // 3連単の払戻金額（取れたときだけ）
        if (payout3t != null) {
            Text(
                text = NoBreak.keep("3連単 ${Fmt.yen(payout3t.toDouble())}"),  // 例: 3連単 12,340円
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        }
    }
}

/** 1着艇を示す小さな艇色チップ（数字入り）。KyoteiComponents の laneColor を流用。 */
@Composable
private fun SmallLaneChip(lane: Int) {
    val bg = laneColor(lane)
    // 白(1)・黄(5)は明るいので文字を黒に
    val textColor = if (lane == 1 || lane == 5) Color.Black else Color.White
    Box(
        modifier = Modifier
            // 中の数字が欠けないように、四角も文字の倍率で広げる
            .size(20.dp * LocalDensity.current.fontScale)
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(5.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = lane.toString(),
            style = MaterialTheme.typography.labelMedium,  // 12sp未満は使わない（2026-10-23 UiKit）
            fontWeight = FontWeight.Bold,
            color = textColor
        )
    }
}

/**
 * 的中バッジ。
 *  true = 「的中」（良好の緑の札）/ false = 「不的中」・null = 「結果待ち」（通常の灰の札）。
 * 2026-10-23 UiKit：色の直書きをやめ ToneChip にする（ダークでも白い板にならない）
 */
@Composable
private fun HitBadge(hit: Boolean?) {
    when (hit) {
        true -> ToneChip(text = "的中", tone = Tone.OK)
        false -> ToneChip(text = "不的中", tone = Tone.NORMAL)
        null -> ToneChip(text = "結果待ち", tone = Tone.NORMAL)
    }
}
