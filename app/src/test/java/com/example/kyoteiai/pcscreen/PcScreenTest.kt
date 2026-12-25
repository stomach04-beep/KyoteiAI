package com.example.kyoteiai.pcscreen

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.kyoteiai.EvPickWorker
import com.example.kyoteiai.HotRaceWorker
import com.example.kyoteiai.MainActivity
import com.example.kyoteiai.data.FeedRepository
import com.example.kyoteiai.data.OddsRepository
import com.example.kyoteiai.ui.theme.ThemePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 本物の MainActivity を PC 上で起動して画面を描く（2026-12-22。手本は YoutubeGroq の同じ名前の試験）。
 * 通信の入口（予想フィード・着順・オッズ）は PcFakes.kt で差し替え、記録は PcSample.kt の架空の値を本物の保存関数で書く。
 * 本物の Application は使わない（裏の仕事と通知チャンネルを作らせない）。
 * 試験に入っていない物：ホーム画面ウィジェット・通知・通知の「投票へ」中継画面・ブラウザへの移動・本物の通信。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36], application = Application::class,
    shadows = [FakeFeedRepo::class, FakeResultRepo::class, FakeOddsRepo::class, FixedPast::class],
    qualifiers = "ja-rJP-w360dp-h780dp-xxhdpi")
class PcScreenTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** 明暗 × 文字の大きさ（1.15 は利用者のスマホ、1.3 は余裕を見た大きめ） */
    private data class Look(val dark: Boolean, val scale: Float) {
        val tag get() = (if (dark) "dark" else "light") + "_" + (scale * 100).toInt()
    }

    private val looks = listOf(false, true).flatMap { d -> listOf(1.0f, 1.15f, 1.3f).map { Look(d, it) } }

    /**
     * 分かっていて許す疑いか（bad は「画面_明暗_倍率 疑い」）。増やすときは理由を書く。
     * ① 横タブ「カレンダー」の1.3倍だけの欠け：タブの列は共通部品 ScreenTabs（原本は _shared）なのでアプリ側で直さない。
     *    利用者のスマホの1.15倍では欠けない
     * ② 今日タブの締切済みの行の薄い文字（比2.2〜2.7）：2026-10-23 に「締切済みは薄くして、もう終わったことを示す」と決めた見た目
     * ③ 画面下の知らせは中身の上に重ねて出す物なので、下の文字との重なり（購入を記録した直後だけ）
     */
    private fun allowed(bad: String): Boolean {
        val screen = bad.substringBefore(' ')
        val what = bad.substringAfter(' ')
        if (what == "CUT「カレンダー」" && screen.endsWith("_130")) return true
        if (screen.startsWith("detail_recorded_") && what.startsWith("OVERLAP") && what.contains("記録しました")) return true
        return screen.startsWith("today_") && PAST_PALE.matches(what)
    }

    @Before
    fun prepare() {
        PcScreenKit.catchUpClock()
        forgetViewModelFactory()
        // 念のため、差し替え漏れがあっても外へ出ないように空きの宛先へ向ける
        listOf("http", "https").forEach {
            System.setProperty("$it.proxyHost", "127.0.0.1")
            System.setProperty("$it.proxyPort", "9")
        }
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        FakeFeedRepo.result = remote()
        FakeResultRepo.results = PcSample.results
        FakeResultRepo.hang = emptySet()
        FakeOddsRepo.result = PcSample.odds()
    }

    /** AndroidViewModel の既定の工場は JVM に1個で、最初の試験の Application を握り続けるので空に戻す */
    private fun forgetViewModelFactory() {
        val factory = ViewModelProvider.AndroidViewModelFactory::class.java
        val holders = listOf(factory) + factory.declaredClasses.toList()
        for (holder in holders) for (f in holder.declaredFields) {
            if (java.lang.reflect.Modifier.isStatic(f.modifiers) && factory.isAssignableFrom(f.type)) {
                f.isAccessible = true
                f.set(null, null)
            }
        }
        for (holder in factory.declaredClasses) {
            val companion = factory.declaredFields.firstOrNull { it.type == holder && java.lang.reflect.Modifier.isStatic(it.modifiers) }
                ?.apply { isAccessible = true }?.get(null) ?: continue
            for (f in holder.declaredFields) if (factory.isAssignableFrom(f.type) && !java.lang.reflect.Modifier.isStatic(f.modifiers)) {
                f.isAccessible = true
                f.set(companion, null)
            }
        }
    }

    private fun remote(
        feed: com.example.kyoteiai.data.Feed? = PcSample.feed(), fromRemote: Boolean = true,
    ) = FeedRepository.Result(feed, fromRemote)

    // ---- 撮って調べる ----

    /** before は1枚ごとの起動の前（偽の返事を戻す）、navigate は起動の後の操作 */
    private fun shootAll(
        screen: String, mustShow: List<String>, tall: Int = 780, before: () -> Unit = {}, navigate: () -> Unit = {},
    ): List<String> = looks.flatMap { look ->
        RuntimeEnvironment.setQualifiers("+h${tall}dp")
        RuntimeEnvironment.setFontScale(look.scale)
        ThemePrefs.set(context, if (look.dark) ThemePrefs.MODE_DARK else ThemePrefs.MODE_LIGHT)
        before()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { check(it.application === context) { "別の Application で動いている" } }
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(2_000)   // 1秒待ってから出る読み込みの印まで進める
            navigate()
            rule.waitForIdle()
            // 中身が増えた直後は、前の並びの絵が撮れることがある（詳細画面の下のボタンで発生）。時計を進めて1回描かせておく
            rule.mainClock.advanceTimeBy(500)
            PcScreenKit.capture(rule)
            // 先に撮る（狙った文字が無くて止まったときも、何が出ていたかを画像で見られる）
            val bitmap = PcScreenKit.capture(rule)
            PcScreenKit.save(bitmap, "${screen}_${look.tag}")
            PcScreenKit.requireTexts(rule, *mustShow.toTypedArray())
            assertTrue("文字を1つも調べていない：$screen ${look.tag}", PcScreenKit.textCount(rule) > 0)
            val bad = PcScreenKit.problems(rule, bitmap) + brokenNumbers()
            println("PCTEXT ${screen}_${look.tag} 疑い=$bad")
            bad.map { b -> "${screen}_${look.tag} $b" }
        }
    }

    /** 数字の途中・数字と単位の間で行が折れている文字（共通の判定 CUT・SPLIT では見つからない） */
    private fun brokenNumbers(skip: (SemanticsNode) -> Boolean = { false }): List<String> {
        val found = mutableListOf<String>()
        PcScreenKit.eachText(rule, skip) { _, r ->
            val t = r.layoutInput.text.text
            val broken = (0 until r.lineCount - 1).any { line ->
                val end = r.getLineEnd(line)
                end in 1 until t.length && t[end - 1] in NUM_HEAD && t[end] in NUM_TAIL
            }
            if (broken) found += "NUMBREAK「$t」"
        }
        return found
    }

    private fun assertClean(all: List<String>) {
        val bad = all.filterNot(::allowed)
        assertTrue("文字の欠け・読めない色の疑い：\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    /** 画面に置かれている部品だけ（横タブが先に作る隣のタブの同じ文字を掴まない） */
    private val placed = SemanticsMatcher("画面に置かれている") { it.layoutInfo.isPlaced }

    /** 画面に出るまで待つ（裏の読み込みは waitForIdle では待てない） */
    private fun await(text: String) = rule.waitUntil(20_000) {
        rule.onAllNodesWithText(text, substring = true).filter(placed).fetchSemanticsNodes().isNotEmpty()
    }

    /** 文字を押す（縦に送れる中なら見える所まで送ってから） */
    private fun tap(text: String, sub: Boolean = false) {
        await(text)
        val node = rule.onAllNodesWithText(text, substring = sub).filter(placed).onFirst()
        runCatching { node.performScrollTo() }
        node.performClick()
        rule.waitForIdle()
    }

    private fun tapGear() {
        rule.onNodeWithContentDescription("設定").performClick()
        rule.waitForIdle()
    }

    // ---- 今日タブ ----

    /** 予想あり：狙い目・◎C'・締切済みの混ざり・収集の状況を開く */
    @Test
    fun today_full() {
        PcSample.savePicks(context)
        PcSample.saveRunLog(context)
        assertClean(shootAll("today_full", listOf("本日の狙い目", "締切済み", "締切 15:45", "◎C' = ", "収集の状況", "累計"), tall = 1500) {
            await("◎C' = ")
            tap("収集の状況", sub = true)
        })
    }

    /** 実際のスマホの高さ（固定の部分で一覧がどれだけ残るかを見る） */
    @Test
    fun today_phone() {
        PcSample.savePicks(context)
        assertClean(shootAll("today_phone", listOf("本日の狙い目", "狙い目のみ表示")) { await("◎C' = ") })
    }

    @Test
    fun today_no_hot() = assertClean(shootAll("today_no_hot", listOf("狙い目レースはありません"), before = {
        FakeFeedRepo.result = remote(PcSample.feed(list = PcSample.races.filter { !it.isHot }))
    }) {
        rule.onAllNodes(isToggleable()).filter(placed).onFirst().performClick()
        rule.waitForIdle()
    })

    /** 今日の予想が無い（古い予想） */
    @Test
    fun today_old() = assertClean(shootAll("today_old", listOf("今日の予想がまだありません", "再試行"), before = {
        FakeFeedRepo.result = remote(PcSample.feed(PcSample.today.minusDays(3)))
    }))

    @Test
    fun today_tomorrow() = assertClean(shootAll("today_tomorrow", listOf("今日の予想を取れません"), before = {
        FakeFeedRepo.result = remote(PcSample.feed(PcSample.today.plusDays(1)))
    }))

    /** 通信できず、アプリに入っている見本を表示 */
    @Test
    fun today_offline_sample() = assertClean(shootAll("today_offline_sample", listOf("の見本を表示中"), before = {
        FakeFeedRepo.result = remote(PcSample.feed(PcSample.today.minusDays(150)), fromRemote = false)
    }))

    @Test
    fun today_nothing() = assertClean(shootAll("today_nothing", listOf("予想を取得できませんでした", "再試行"), before = {
        FakeFeedRepo.result = remote(null, fromRemote = false)
    }))

    /** 古い予想を表示中に「再試行」して失敗した */
    @Test
    fun today_retry_failed() = assertClean(shootAll("today_retry_failed", listOf("予想を取り直せませんでした", "通信できないため"), before = {
        FakeFeedRepo.result = remote(PcSample.feed(PcSample.today.minusDays(1)))
    }) {
        await("今日の予想がまだありません")
        FakeFeedRepo.result = remote(null, fromRemote = false)
        tap("再試行")
    })

    /** 取り直し中（返事が来ない） */
    @Test
    fun today_retrying() = assertClean(shootAll("today_retrying", listOf("予想を取り直しています"), before = {
        FakeFeedRepo.result = remote(PcSample.feed(PcSample.today.minusDays(1)))
    }) {
        await("今日の予想がまだありません")
        FakeFeedRepo.result = null
        tap("再試行")
    })

    @Test
    fun today_loading() = assertClean(shootAll("today_loading", listOf("本日の狙い目"), before = { FakeFeedRepo.result = null }))

    // ---- 結果タブ ----

    private fun openResults() {
        tap("結果")
    }

    /** 的中・不的中・結果待ちと、収支4行（件数が4桁） */
    @Test
    fun results_full() {
        PcSample.savePicks(context)
        PcSample.saveBets(context)
        assertClean(shootAll("results_full", listOf(DONE, "A参考(今日)", "不的中", "着順は結果待ちです", "判定対象"), tall = 1700) {
            openResults()
            await(DONE)
            rule.waitUntil(20_000) { rule.onAllNodesWithText("突合中", substring = true).fetchSemanticsNodes().isEmpty() }
        })
    }

    /** 実際のスマホの高さ */
    @Test
    fun results_phone() {
        PcSample.savePicks(context)
        PcSample.saveBets(context)
        assertClean(shootAll("results_phone", listOf("レース", "的中率", "更新")) { openResults(); await(DONE) })
    }

    /** 履歴・通知ログ・「判定対象」の読み方を開く */
    @Test
    fun results_history() {
        PcSample.savePicks(context)
        PcSample.saveNotifLog(context)
        assertClean(shootAll("results_history", listOf("直近7日分のみ表示", "結果待ち", "見送りへ変更", "対象外・データ不足"), tall = 3600) {
            openResults()
            await(DONE)
            rule.waitUntil(20_000) { rule.onAllNodesWithText("突合中", substring = true).fetchSemanticsNodes().isEmpty() }
            tap("「判定対象」の読み方", sub = true)
            tap("通知ログ（時系列）")
            tap("◎確定レースの履歴", sub = true)
            await("見送りへ変更")
        })
    }

    /** 夜の一番長い値（的中87／144レース）。確定結果は端末の控えに先に書いて、取得を待たない */
    @Test
    fun results_many() {
        val list = (1..144).map { i ->
            PcSample.races[0].copy(stadium = "%02d".format(11 + (i - 1) / 12), raceNo = 1 + (i - 1) % 12)
        }
        val ymd = PcSample.today.toString().replace("-", "")
        val edit = context.getSharedPreferences("result_cache", Context.MODE_PRIVATE).edit()
        list.forEachIndexed { i, r ->
            edit.putString("$ymd-${r.stadium}-${r.raceNo}", if (i < 87) "1,3,5,123450,140" else "2,3,5,1230,140")
        }
        edit.commit()
        assertClean(shootAll("results_many", listOf("/ 144レース", "87"), before = {
            FakeFeedRepo.result = remote(PcSample.feed(list = list))
        }) { openResults(); await(DONE) })
    }

    /** 記録が1つも無い・締切を過ぎたレースも無い */
    @Test
    fun results_empty() = assertClean(shootAll("results_empty", listOf("まだ終了したレースがありません", "まだ記録がありません", "まだ通知の記録がありません"), tall = 1500, before = {
        FakeFeedRepo.result = remote(PcSample.feed(list = PcSample.races.filter { it.deadline >= "12:00" }))
    }) {
        openResults()
        tap("通知ログ（時系列）")
        tap("◎確定レースの履歴", sub = true)
    })

    @Test
    fun results_no_feed() = assertClean(shootAll("results_no_feed", listOf("先に「今日」タブを開いてください"), before = {
        FakeFeedRepo.result = remote(null, fromRemote = false)
    }) { openResults() })

    /** 同じ画面を縦長で（文字1.3倍だと一言が画面の下に隠れて、折れ方を見られないため。2026-12-25） */
    @Test
    fun results_no_feed_tall() = assertClean(shootAll("results_no_feed_tall", listOf("先に「今日」タブを開いてください"), tall = 1000, before = {
        FakeFeedRepo.result = remote(null, fromRemote = false)
    }) { openResults() })

    /** 着順の取得中 */
    @Test
    fun results_loading() = assertClean(shootAll("results_loading", listOf("取得中"), before = {
        FakeResultRepo.hang = setOf("01-1", "01-2", "02-3", "02-4")
    }) {
        openResults()
        await("取得中")
    })

    // ---- カレンダー ----

    @Test
    fun calendar() = assertClean(shootAll("calendar", listOf("初レース締切", "見本湖")) { tap("カレンダー") })

    @Test
    fun calendar_empty() = assertClean(shootAll("calendar_empty", listOf("本日開催の情報がありません"), before = {
        FakeFeedRepo.result = remote(null, fromRemote = false)
    }) { tap("カレンダー") })

    // ---- レース詳細 ----

    private fun openDetail() {
        tap("試験浜 12R")
        await("AI予想（勝率の高い順）")
    }

    private fun fetchOdds(expect: String) {
        openDetail()
        tap("オッズ取得して期待値を見る")
        await(expect)
    }

    @Test
    fun detail_before() = assertClean(
        shootAll("detail_before", listOf("準優勝戦", "オッズ取得して期待値を見る", "このレースの投票へ")) { openDetail() })

    @Test
    fun detail_fetching() = assertClean(shootAll("detail_fetching", listOf("取得中…"), before = { FakeOddsRepo.result = null }) {
        fetchOdds("取得中…")
    })

    @Test
    fun detail_not_on_sale() = assertClean(shootAll("detail_not_on_sale", listOf("まだ発売されていません", "オッズを再取得する"), before = {
        FakeOddsRepo.result = OddsRepository.OddsFetchResult(true, emptyMap(), emptyMap())
    }) { fetchOdds("まだ発売されていません") })

    /** ◎1点・人気薄・買い・見送り・オッズなし・3連単10件・購入の記録ボタン */
    @Test
    fun detail_odds() = assertClean(shootAll("detail_odds", listOf("◎1点", "人気薄", "買い", "見送り", "オッズなし", "非推奨", "号艇を買った"), tall = 2400) {
        fetchOdds("号艇を買った")
    })

    @Test
    fun detail_no_trifecta() = assertClean(shootAll("detail_no_trifecta", listOf("計算できる3連単オッズがありませんでした"), tall = 2200, before = {
        FakeOddsRepo.result = PcSample.odds(trifecta = false)
    }) { fetchOdds("計算できる3連単オッズがありませんでした") })

    /** 「買った」を押した直後（画面下の知らせと取消ボタン） */
    @Test
    fun detail_recorded() = assertClean(shootAll("detail_recorded", listOf("購入記録済み", "記録しました"), tall = 2400, before = {
        java.io.File(context.filesDir, "bets.json").delete()
    }) {
        fetchOdds("号艇を買った")
        tap("号艇を買った", sub = true)
        await("購入記録済み")
        await("記録しました")
    })

    // ---- 設定 ----

    private fun settingsPrefs(ev: Boolean, targetOnly: Boolean, hot: Boolean) {
        context.getSharedPreferences(HotRaceWorker.PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(EvPickWorker.KEY_EV_NOTIFY_ENABLED, ev)
            .putBoolean(EvPickWorker.KEY_TARGET_ONLY_NOTIFY, targetOnly)
            .putBoolean("hot_notify_enabled", hot).apply()
    }

    @Test
    fun settings_default() = assertClean(shootAll("settings_default", listOf("C'成立を通知する", "配色", "ダーク (暗い)", "タブの並び順"), tall = 2400, before = {
        settingsPrefs(ev = false, targetOnly = false, hot = false)
    }) { tapGear() })

    @Test
    fun settings_all_on() = assertClean(shootAll("settings_all_on", listOf("有効（判定対象の◎だけ通知）", "90%以上（ごく少数）"), tall = 3000, before = {
        settingsPrefs(ev = true, targetOnly = true, hot = true)
    }) { tapGear() })

    // ---- 字体 ----

    /** スマホと同じ字体で描けているか（確かめ方は共通部品にある） */
    @Test
    fun uses_phone_font() = assertEquals(emptyList<String>(), PcScreenKit.phoneFontProblems())

    // ---- 陽性対照：わざと壊した見本を見つけられるか、正しい見本を見逃してよいか ----

    @Test
    fun control_finds_broken_texts() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    Column(Modifier.background(Color.White)) {
                        Text("ソーシャル", Modifier.width(40.dp), fontSize = 14.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text("256件", Modifier.width(30.dp), fontSize = 14.sp)
                        Text("横に切れる金額", Modifier.width(60.dp), fontSize = 14.sp, softWrap = false)
                        Text("下が切れる文字", Modifier.height(8.dp), fontSize = 14.sp)
                        Text("地に溶けた文字", color = Color(0xFFE0E0E0), fontSize = 14.sp)
                        Text("▲+1,234,567円", Modifier.width(50.dp), fontSize = 14.sp)
                        // 重ねて置く箱に2行を入れた見本（縦に並べる枠を忘れた形）
                        Box { Text("重なる上の行", fontSize = 14.sp); Text("重なる下の行", fontSize = 14.sp) }
                        // 正しい見本。これが当たったら見つけすぎ
                        Text("正しい1行", fontSize = 14.sp)
                        Text("累計の説明 12,345円", Modifier.width(90.dp), fontSize = 14.sp)
                    }
                }
            }
            rule.waitForIdle()
            val bitmap = PcScreenKit.capture(rule)
            PcScreenKit.save(bitmap, "control")
            val found = (PcScreenKit.problems(rule, bitmap) + brokenNumbers()).map { it.substringBefore("」") + "」" }.sorted()
            println("PCCONTROL $found")
            assertEquals(
                listOf("CUT「ソーシャル」", "CUT「下が切れる文字」", "CUT「横に切れる金額」", "NUMBREAK「256件」", "NUMBREAK「▲+1,234,567円」",
                    "OVERLAP「重なる上の行」", "PALE「地に溶けた文字」", "SPLIT「256件」").sorted(),
                found.filterNot { it == "PALE「下が切れる文字」" },
            )
        }
    }

    private companion object {
        /** 画面の「最終取得」は改行させない印（U+2060）を挟んでいるので、その形で探す */
        val DONE = "最終取得".toList().joinToString("\u2060")

        /** 締切済みの行の文字（締切の時刻・本命の艇番・選手名）の「薄い」だけを指す */
        val PAST_PALE = Regex("PALE「(締切済み (08:32|09:05|10:40|11:15)|本命 [1-6]号艇|架空長太郎|見本一郎|試験次郎|仮名三郎助|例示四郎|模擬五郎)」2\\.[0-9]")
        /** 行の最後がこの字で、次の行の頭が NUM_TAIL なら、数字の途中で折れている */
        val NUM_HEAD = "0123456789,.▲▼+-−±".toSet()
        val NUM_TAIL = "0123456789,.円%％件本日回票億倍分時点号艇R番レ万着字".toSet()
    }
}
