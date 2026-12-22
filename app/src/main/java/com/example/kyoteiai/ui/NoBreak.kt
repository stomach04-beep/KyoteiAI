package com.example.kyoteiai.ui

/**
 * v2.17：行の折り返しで、数字と単位（「3／分前」「45,600／円」）が別の行に分かれないようにする小道具。
 * 間に「改行させない印」U+2060（幅0で見えない）を入れる。PC の画面試験で見つかった崩れの直し。
 * 画面に出す直前の文字だけに使う（判定・保存に使う文字には入れない）。
 */
internal object NoBreak {
    private const val WJ = '\u2060'
    private const val DIGITS = "0123456789"
    private const val UNITS = "0123456789,.円%％件回点倍分レ"

    /** 数字のかたまり（桁区切り・小数点・単位まで）の中で折れないようにする */
    fun numbers(text: String): String {
        val sb = StringBuilder(text.length + 8)
        for (i in text.indices) {
            val c = text[i]
            if (i > 0) {
                val p = text[i - 1]
                val inNumber = (p in DIGITS && c in UNITS) || ((p == ',' || p == '.') && c in DIGITS)
                if (inNumber) sb.append(WJ)
            }
            sb.append(c)
        }
        return sb.toString()
    }

    /** 文字全体を1つのかたまりにする（入らなければ丸ごと次の行へ送る。短い文だけに使う） */
    fun keep(text: String): String = text.toList().joinToString(WJ.toString())
}
