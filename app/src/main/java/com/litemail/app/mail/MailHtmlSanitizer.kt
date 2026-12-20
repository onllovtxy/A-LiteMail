package com.litemail.app.mail

import java.util.Locale

/**
 * Email HTML sanitizer & preview helper inspired by OpenWren's `parse.rs` and `HtmlBody.tsx`.
 * Strips active content (scripts, iframes, embeds, forms, image maps, event handlers,
 * javascript: URLs, CSS positioning) while preserving clean readable layout for email WebViews.
 */
object MailHtmlSanitizer {
    private val BLOCKED_PAIRED_TAGS = Regex(
        "<(script|iframe|object|embed|applet|form|map|noscript|template)[^>]*>[\\s\\S]*?</\\1>",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val BLOCKED_SINGLE_TAGS = Regex(
        "</?(script|iframe|object|embed|applet|form|input|button|select|textarea|meta|base|link|map|area|noscript|template)\\b[^>]*>",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val STYLE_BLOCK_REGEX = Regex(
        "<style\\b[^>]*>([\\s\\S]*?)</style>",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val EVENT_ATTR_QUOTED = Regex(
        "\\s+on[a-z]+\\s*=\\s*(?:\"[^\"]*\"|'[^']*')",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val EVENT_ATTR_UNQUOTED = Regex(
        "\\s+on[a-z]+\\s*=\\s*[^\\s>]+",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val USEMAP_ATTR = Regex(
        "\\s+usemap\\s*=\\s*(?:\"[^\"]*\"|'[^']*'|[^\\s>]+)",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val DANGEROUS_URI_ATTR = Regex(
        "(href|src|action|xlink:href)\\s*=\\s*([\"']?)\\s*(?:javascript|vbscript|data\\s*:\\s*text/html)[^\"'\\s>]*\\2",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val INLINE_STYLE_DOUBLE = Regex(
        "\\bstyle\\s*=\\s*\"([^\"]*)\"",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val INLINE_STYLE_SINGLE = Regex(
        "\\bstyle\\s*=\\s*'([^']*)'",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val REMOTE_IMAGE_REGEX = Regex(
        "<img\\b[^>]*\\bsrc\\s*=\\s*[\"']?\\s*https?:",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val CSS_IMPORT_OR_REMOTE_URL = Regex(
        "@import[^;]*;|expression\\s*\\([^)]*\\)|behavior\\s*:[^;]*;?",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val CSS_WHITE_SPACE = Regex("white-space\\s*:[^;{}]+;?", RegexOption.IGNORE_CASE)

    fun sanitizeHtml(rawHtml: String): String {
        var html = rawHtml
        html = BLOCKED_PAIRED_TAGS.replace(html, "")
        html = BLOCKED_SINGLE_TAGS.replace(html, "")
        html = STYLE_BLOCK_REGEX.replace(html) { match ->
            val cleanedCss = sanitizeCssBlock(match.groupValues[1])
            if (cleanedCss.isBlank()) "" else "<style>$cleanedCss</style>"
        }
        html = EVENT_ATTR_QUOTED.replace(html, "")
        html = EVENT_ATTR_UNQUOTED.replace(html, "")
        html = USEMAP_ATTR.replace(html, "")
        html = DANGEROUS_URI_ATTR.replace(html, "$1=\"\"")
        html = INLINE_STYLE_DOUBLE.replace(html) { m ->
            val safe = withoutPositioning(m.groupValues[1])
            if (safe.isBlank()) "" else "style=\"$safe\""
        }
        html = INLINE_STYLE_SINGLE.replace(html) { m ->
            val safe = withoutPositioning(m.groupValues[1])
            if (safe.isBlank()) "" else "style='$safe'"
        }
        return html
    }

    /**
     * Ported from OpenWren `without_positioning`: strips CSS comments and drops any
     * `position` or escaped CSS property declarations so mail content cannot float over UI.
     */
    fun withoutPositioning(style: String): String {
        val noComments = stripCssComments(style)
        return noComments.split(';')
            .mapNotNull { decl ->
                val trimmed = decl.trim()
                if (trimmed.isEmpty()) return@mapNotNull null
                val colon = trimmed.indexOf(':')
                if (colon <= 0) return@mapNotNull null
                val name = trimmed.substring(0, colon).trim().lowercase(Locale.ROOT)
                val validName = name.all { it in 'a'..'z' || it == '-' }
                if (!validName || name == "position" || name == "z-index") return@mapNotNull null
                val value = trimmed.substring(colon + 1)
                if (value.contains("expression(", ignoreCase = true) ||
                    value.contains("javascript:", ignoreCase = true)
                ) {
                    return@mapNotNull null
                }
                trimmed
            }
            .joinToString(";")
    }

    private fun stripCssComments(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val start = input.indexOf("/*", i)
            if (start < 0) {
                out.append(input, i, input.length)
                break
            }
            out.append(input, i, start)
            val end = input.indexOf("*/", start + 2)
            if (end < 0) break
            i = end + 2
        }
        return out.toString()
    }

    private fun sanitizeCssBlock(css: String): String {
        val noComments = stripCssComments(css)
        val noImports = CSS_IMPORT_OR_REMOTE_URL.replace(noComments, "")
        val noPosition = noImports.replace(Regex("position\\s*:[^;{}]+;?", RegexOption.IGNORE_CASE), "")
        // 去掉邮件样式里的 white-space:nowrap（含 @media 里的 !important 规则），
        // 否则固定宽度邮件（如阿里云安全报告）在弹窗窄屏下无法换行、整页横向溢出被裁切。
        // 内联 style 里的 nowrap 保留，由 wrapForWebView 中的标题/段落规则覆盖。
        return noPosition.replace(Regex("white-space\\s*:[^;{}]+;?", RegexOption.IGNORE_CASE), "")
    }

    fun hasRemoteImages(html: String?): Boolean =
        !html.isNullOrBlank() && REMOTE_IMAGE_REGEX.containsMatchIn(html)

    fun extractPreview(plainText: String?, html: String?, maxLength: Int = 140): String {
        val source = when {
            !plainText.isNullOrBlank() -> plainText
            !html.isNullOrBlank() -> htmlToPlainText(html)
            else -> ""
        }
        val normalized = WHITESPACE_REGEX.replace(source.trim(), " ")
        return if (normalized.length <= maxLength) normalized else normalized.take(maxLength).trimEnd()
    }

    fun htmlToPlainText(html: String): String {
        var text = BLOCKED_PAIRED_TAGS.replace(html, " ")
        text = STYLE_BLOCK_REGEX.replace(text, " ")
        text = text.replace(Regex("<(br|p|div|tr|li|h[1-6])\\b[^>]*>", RegexOption.IGNORE_CASE), "\n")
        text = HTML_TAG_REGEX.replace(text, " ")
        return decodeCommonEntities(text)
    }

    private fun decodeCommonEntities(input: String): String = input
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")

    fun wrapForWebView(
        sanitizedHtml: String,
        allowRemoteImages: Boolean = true
    ): String {
        val imgSrc = if (allowRemoteImages) "data: cid: https: http:" else "data: cid:"
        // 兼容旧版缓存：旧版清洗结果里仍带 @media 的 white-space:nowrap!important，
        // 这里在渲染前再剥一次，避免已缓存的邮件正文继续横向溢出。
        val cleanHtml = STYLE_BLOCK_REGEX.replace(sanitizedHtml) { m ->
            m.value.replace(CSS_WHITE_SPACE, "")
        }
        return buildString {
            append("<!doctype html><html><head>")
            append("<meta charset=\"utf-8\">")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">")
            append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; script-src 'none'; img-src ")
            append(imgSrc)
            append("; style-src 'unsafe-inline';\">")
            append("<style>")
            append("html, body { margin: 0; padding: 0; background: transparent; }")
            append("body { font-family: -apple-system, BlinkMacSystemFont, 'PingFang SC', 'Noto Sans CJK SC', sans-serif; ")
            append("font-size: 14px; line-height: 1.65; color: #1C1C1E; overflow-wrap: anywhere; word-break: break-word; }")
            append("pre, code { white-space: pre-wrap; word-break: break-word; font-size: 12.5px; }")
            append("a { color: #2563EB; text-decoration: none; }")
            append("blockquote { margin: 8px 0 8px 4px; padding-left: 10px; border-left: 3px solid #D1D5DB; color: #6B7280; }")
            append("</style></head><body>")
            append(cleanHtml)
            // 邮件自带样式位于正文之后，会覆盖 <head> 中的同名规则。
            // 因此把"适配弹窗宽度"的重排规则放在正文末尾，并用 !important 压过
            // 营销/账单类邮件常见的 table 固定宽度与内联样式，避免右侧内容被裁掉。
            append("<style id=\"xy-mail-fit\">")
            // 不能保留邮件自带的 html/body height:100%（会把内容裁成空白）；统一改为 height:auto
            // 并把宽度约束到弹窗内，避免固定宽度的邮件向右溢出被裁掉。
            append("html, body { width: 100% !important; max-width: 100% !important; margin: 0 !important; ")
            append("height: auto !important; overflow-x: hidden !important; background: transparent !important; }")
            append("html { padding: 0 !important; }")
            append("body { box-sizing: border-box !important; padding: 12px 14px 20px !important; }")
            // min-width:0 不能省：部分邮件在按钮/标题上用 min-width:300px 之类的固定最小宽度，
            // 会把整张表格撑得比屏幕宽，导致右侧裁切、左侧留白。
            append("* { max-width: 100% !important; min-width: 0 !important; box-sizing: border-box !important; }")
            append("img { max-width: 100% !important; height: auto !important; border-radius: 6px; }")
            append("table { width: 100% !important; max-width: 100% !important; border-collapse: collapse !important; }")
            // 固定宽度的多列表格邮件（如 width=760 的告警邮件）不能强压列宽，
            // 否则文字会被挤成每行三五个字的窄条；让单元格按内容自适应宽度。
            append("td, th { width: auto !important; max-width: 100% !important; vertical-align: top; white-space: normal !important; word-break: break-word !important; }")
            // 部分邮件用固定高度承载单行文案，换行后会和下一段重叠
            append("p { height: auto !important; }")
            // 覆盖标题/链接上的内联 white-space:nowrap，避免长标题撑宽整封邮件
            append("h1, h2, h3, h4, h5, h6, p, div, a, li { white-space: normal !important; word-break: break-word !important; overflow-wrap: anywhere !important; }")
            append("pre, code { white-space: pre-wrap !important; word-break: break-word !important; }")
            append("</style>")
            append("</body></html>")
        }
    }
}
