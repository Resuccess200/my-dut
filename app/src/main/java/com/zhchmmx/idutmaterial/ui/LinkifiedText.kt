package com.zhchmmx.idutmaterial.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextDecoration

// 只认 ASCII 的 URL 字符（RFC 3986），中文、全角标点一律视为链接结束，
// 避免把「，注：请在校园网环境下…」这类正文一起吞进链接。
private val URL_REGEX = Regex("""https?://[A-Za-z0-9._~:/?#\[\]@!$&()*+,;=%-]+""", RegexOption.IGNORE_CASE)
private const val URL_TRAILING = ".,;:!?)]}"

/**
 * 把正文里的 http(s) 链接变成可点的超链接。
 *
 * - 纯文本：正则找 URL，给对应区间加 LinkAnnotation.Url；
 * - HTML：先交给 AnnotatedString.fromHtml 保留 <a href>，再补上正文里裸写的 URL；
 * - 点击统一走 onOpenUrl，由消息页决定用内置 WebView 打开。
 */
@Composable
fun LinkifiedText(
    text: String,
    style: TextStyle,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val linkStyles = remember(linkColor) {
        TextLinkStyles(
            style = SpanStyle(
                color = linkColor,
                textDecoration = TextDecoration.Underline
            )
        )
    }
    val currentOnOpenUrl = rememberUpdatedState(onOpenUrl)

    val annotated = remember(text, linkStyles) {
        val base = AnnotatedString.fromHtml(
            htmlString = text,
            linkStyles = linkStyles,
            linkInteractionListener = { link ->
                if (link is LinkAnnotation.Url) {
                    currentOnOpenUrl.value(link.url)
                }
            }
        )

        val existingLinks = base.getLinkAnnotations(0, base.length)
        val builder = AnnotatedString.Builder(base)
        URL_REGEX.findAll(base.text).forEach { match ->
            val url = match.value.trimEnd { it in URL_TRAILING }
            if (url.length <= "https://".length) return@forEach
            val start = match.range.first
            val end = start + url.length
            val alreadyLinked = existingLinks.any { it.start <= start && it.end >= end }
            if (!alreadyLinked) {
                builder.addLink(
                    LinkAnnotation.Url(
                        url = url,
                        styles = linkStyles,
                        linkInteractionListener = { currentOnOpenUrl.value(url) }
                    ),
                    start = start,
                    end = end
                )
            }
        }
        builder.toAnnotatedString()
    }

    Text(
        text = annotated,
        style = style,
        modifier = modifier
    )
}
