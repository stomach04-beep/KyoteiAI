package com.example.kyoteiai.pcscreen

import android.content.Context
import com.example.kyoteiai.data.BetRecord
import com.example.kyoteiai.data.BetRepository
import com.example.kyoteiai.data.BoatPred
import com.example.kyoteiai.data.Feed
import com.example.kyoteiai.data.NotifLogRepository
import com.example.kyoteiai.data.OddsRepository
import com.example.kyoteiai.data.PickLogRepository
import com.example.kyoteiai.data.PickRecord
import com.example.kyoteiai.data.RacePred
import com.example.kyoteiai.data.ResultRepository
import com.example.kyoteiai.data.RunLogStore
import com.example.kyoteiai.data.Venue
import java.time.LocalDate

/** 見本は全部架空（場の名前・選手名・成績・金額） */
object PcSample {

    val today: LocalDate = LocalDate.now()

    private val names = listOf("架空長太郎", "見本一郎", "試験次郎", "仮名三郎助", "例示四郎", "模擬五郎")
    private val classes = listOf("A1", "A2", "B1", "B2", "A1", "B1")

    private fun race(
        stadium: String, stadiumName: String, no: Int, deadline: String, prob: Double, lane: Int = 1,
        kind: String = "予選", hot: Boolean = prob >= 0.7, probs: List<Double>? = null,
    ): RacePred {
        // 本命に prob、残りを5艇へ分ける
        val rest = (1.0 - prob)
        val share = listOf(0.34, 0.26, 0.19, 0.13, 0.08)
        var k = 0
        val boats = (1..6).map { l ->
            val p = probs?.get(l - 1) ?: if (l == lane) prob else rest * share[k++]
            BoatPred(l, names[(l + no) % 6], classes[(l - 1) % 6], p)
        }
        val top = boats[lane - 1]
        return RacePred(stadium, stadiumName, no, deadline, kind, lane, top.racerName, top.prob, hot, boats)
    }

    /** 締切済み（12:00 より前）と締切前を混ぜる。◎・○・印なし・長い場名と2桁R */
    val races = listOf(
        race("01", "架空川", 1, "08:32", 0.72),
        race("01", "架空川", 2, "09:05", 0.58, lane = 2),
        race("02", "見本湖", 3, "10:40", 0.41, lane = 3),
        race("02", "見本湖", 4, "11:15", 0.66, lane = 4),
        race("03", "試験浜", 12, "15:45", 0.72, kind = "準優勝戦", probs = listOf(0.72, 0.21, 0.03, 0.02, 0.015, 0.005)),
        race("03", "試験浜", 11, "16:10", 0.71, lane = 5, kind = "朝から選抜戦"),
        race("01", "架空川", 10, "17:20", 0.55, lane = 6),
        race("02", "見本湖", 12, "20:47", 0.38, lane = 1, kind = "優勝戦"),
    )

    private val venues = listOf(
        Venue("01", "架空川", 12, "08:32"), Venue("02", "見本湖", 12, "10:40"), Venue("03", "試験浜", 12, "15:05"))

    fun feed(date: LocalDate = today, list: List<RacePred> = races, venueList: List<Venue> = venues) =
        Feed(date.toString(), "08:00", "v3", "ok", list.count { it.isHot }, venueList, list)

    /** 締切済みの4レースのうち3つは確定（的中2・不的中1）、1つは結果待ち */
    val results = mapOf(
        "01-1" to ResultRepository.RaceResult(1, 3, 5, 123_450, 140),
        "01-2" to ResultRepository.RaceResult(2, 1, 4, 1_230, 12_340),
        "02-3" to ResultRepository.RaceResult(5, 6, 1, 45_600, 990),
    )

    private fun pick(
        date: LocalDate, no: Int, lane: Int, settled: Boolean, won: Boolean, refund: Int,
        mins: Int? = 3, odds: Double = 3.4, stadiumName: String = "見本湖",
    ) = PickRecord(
        date.toString(), "09", stadiumName, no, lane, 0.38, odds, 0.38 * odds, "1%d:%02d".format(no % 6, no),
        settled, if (settled) won else null, refund, mins, if (mins == null) null else "1%d:%02d".format(no % 6, no),
    )

    /** ◎の履歴：今日（◎C' の札にもなる）＋9日分＋古い大量の記録（件数が4桁の一番長い形） */
    fun savePicks(context: Context) {
        val list = mutableListOf(
            PickRecord(today.toString(), "01", "架空川", 1, 1, 0.72, 1.8, 1.30, "08:29", true, true, 180, 3, "08:32"),
            PickRecord(today.toString(), "03", "試験浜", 12, 1, 0.72, 1.9, 1.37, "15:42", false, null, 0, 3, "15:45"),
        )
        // 昨日：的中・外れ・結果待ちが混ざる日（結果待ちは表に無いレース番号＝突合しても確定しない）
        list += pick(today.minusDays(1), 12, 1, true, true, 12_890, odds = 128.9)
        list += pick(today.minusDays(1), 7, 4, true, false, 0)
        list += pick(today.minusDays(1), 8, 6, false, false, 0)
        for (d in 2..9) list += pick(today.minusDays(d.toLong()), d, 2, true, d % 3 == 0, if (d % 3 == 0) 340 else 0,
            mins = if (d > 6) null else 4)
        // さらに古い記録（画面には出ないが、累計の件数を大きくする）
        for (i in 0 until 1220) list += pick(
            today.minusDays(10L + i / 12), 1 + i % 12, 1, true, i % 4 == 0, if (i % 4 == 0) 430 else 0,
            mins = if (i % 5 == 0) null else 3)
        list += pick(today.minusDays(300), 3, 1, false, false, 0)
        PickLogRepository.saveAll(context, list)
    }

    fun saveBets(context: Context) {
        val d = today.minusDays(2).toString()
        BetRepository.saveAll(context, (1..12).map {
            BetRecord(d, "09", "見本湖", it, 1, 100, 3.4, 1.29, "12:00", true, it % 3 == 0, if (it % 3 == 0) 340 else 0)
        } + BetRecord(d, "09", "見本湖", 13, 1, 100, 3.4, 1.29, "12:00"))
    }

    fun saveNotifLog(context: Context) {
        NotifLogRepository.add(context, "12/21 16:01", "見本湖11R ◎1号艇 確定 EV1.52",
            "オッズ4.0倍 × 予測38%。締切16:04まであと3分です。判定対象の見本の通知文です")
        NotifLogRepository.add(context, "12/22 09:02", "架空川2R 見送りへ変更",
            "締切3分前の再判定でEVが1.2を下回りました（見本）")
    }

    fun saveRunLog(context: Context) {
        repeat(52) { RunLogStore.noteRun(context, "見本") }
    }

    /** 単勝：◎1点・人気薄・買い・見送り・オッズなしが全部出る並び（確率は検査用レースの値と掛ける） */
    fun odds(trifecta: Boolean = true): OddsRepository.OddsFetchResult {
        // 検査に使う「試験浜12R」の確率（72%・21%・3%…）と掛けて、◎1点 1.37／買い 1.26／人気薄 1.23／見送りになる値
        val win = mapOf<Int, Double?>(
            1 to 1.9, 2 to 6.0, 3 to 41.0,
            4 to 10.0, 5 to 50.0, 6 to null)
        val tri = if (!trifecta) emptyMap() else linkedMapOf(
            "1-2-3" to 12.3, "1-3-2" to 25.6, "1-2-4" to 48.0, "2-1-3" to 98.7, "1-4-5" to 345.6,
            "3-1-2" to 210.0, "6-5-4" to 9999.0, "1-5-6" to 876.5, "4-1-2" to 150.0, "1-6-2" to 432.1, "5-1-3" to 1234.5)
        return OddsRepository.OddsFetchResult(false, win, tri)
    }
}
