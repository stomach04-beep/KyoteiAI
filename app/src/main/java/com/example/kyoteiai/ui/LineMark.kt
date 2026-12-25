package com.example.kyoteiai.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp

// 線画のアクセント（2026-12-25・APP_RULES C10）。意味は隣の文にあるので、読み上げは付けない

/**
 * 0件の知らせ：線画（24dp）と一言を横に並べて真ん中へ。
 * 決まり（C10）の「48dpを文の上に」にしないのは、結果タブの一番下に出るため。上に置くと文が画面の外へ押し出される（2026-12-25 PC の画面試験）
 */
@Composable
fun EmptyNote(@DrawableRes res: Int, text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyMedium) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(res), contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
        // 折れるときは言葉の切れ目で折る
        Text(text, style = style.copy(lineBreak = LineBreak.Heading, localeList = LocaleList("ja")), color = color)
    }
}
