package de.mineking.discord.markdown

import net.dv8tion.jda.api.entities.IMentionable
import net.dv8tion.jda.api.entities.Role
import net.dv8tion.jda.api.entities.emoji.Emoji
import net.dv8tion.jda.api.utils.MarkdownUtil
import net.dv8tion.jda.api.utils.TimeFormat
import java.net.URI
import java.time.Instant

@DslMarker
@Target(AnnotationTarget.CLASS, AnnotationTarget.TYPE)
annotation class MarkdownDsl

/** Builds Discord Markdown without a menu or an interaction. Inline blocks can suspend in suspending callers. */
inline fun markdown(content: MarkdownScope.() -> Unit): String = MarkdownScope().apply(content).toString()

private val OrderedListPrefix = Regex("(?m)^[ \\t]*[0-9]+\\.(?=[ \\t])")

/** Escapes Discord Markdown syntax, not mentions. Configure allowed mentions on the outgoing message separately. */
fun escapeMarkdown(value: String, raw: Boolean = false): String {
    if (raw) return value

    val listPeriods = OrderedListPrefix.findAll(value).map { it.range.last }.toSet()
    return buildString {
        for ((index, character) in value.withIndex()) {
            if (character in "\\*_~`|[]()<>#-" || index in listPeriods) append('\\')
            append(character)
        }
    }
}

sealed class GuildNavigation(val token: String) {
    object Customization : GuildNavigation("customize")
    object Browse : GuildNavigation("browse")
    object Guide : GuildNavigation("guide")
    object LinkedRoles : GuildNavigation("linked-roles")
    class LinkedRole(id: Long) : GuildNavigation("linked-roles:$id") {
        constructor(role: Role) : this(role.idLong)
    }
}

/** Inline content is concatenated as written. Block helpers start on a new line and end with a newline. */
@MarkdownDsl
class MarkdownScope @PublishedApi internal constructor() {
    private val output = StringBuilder()

    fun text(value: String, raw: Boolean = false) {
        output.append(escapeMarkdown(value, raw))
    }
    operator fun String.unaryPlus() = text(this)

    fun newline(count: Int = 1) {
        require(count >= 0) { "The newline count cannot be negative" }
        repeat(count) { output.append('\n') }
    }

    fun bold(value: String, raw: Boolean = false) = inlineContent("**", escapeMarkdown(value, raw))
    inline fun bold(content: MarkdownScope.() -> Unit) = inlineContent("**", markdown(content))

    fun italic(value: String, raw: Boolean = false) = inlineContent("*", escapeMarkdown(value, raw))
    inline fun italic(content: MarkdownScope.() -> Unit) = inlineContent("*", markdown(content))

    fun underline(value: String, raw: Boolean = false) = inlineContent("__", escapeMarkdown(value, raw))
    inline fun underline(content: MarkdownScope.() -> Unit) = inlineContent("__", markdown(content))

    fun strikethrough(value: String, raw: Boolean = false) = inlineContent("~~", escapeMarkdown(value, raw))
    inline fun strikethrough(content: MarkdownScope.() -> Unit) = inlineContent("~~", markdown(content))

    fun spoiler(value: String, raw: Boolean = false) = inlineContent("||", escapeMarkdown(value, raw))
    inline fun spoiler(content: MarkdownScope.() -> Unit) = inlineContent("||", markdown(content))

    /** Code is literal; JDA escapes embedded code delimiters. */
    fun code(value: String) {
        require('\n' !in value && '\r' !in value) { "Inline code cannot contain newlines; use codeBlock" }
        text(MarkdownUtil.monospace(value), raw = true)
    }

    /** Syntax highlighting (including ANSI) uses Discord's language identifiers. */
    fun codeBlock(value: String, language: String = "") {
        require(language.matches(Regex("[A-Za-z0-9_+.#-]*"))) { "Invalid code block language" }
        val body = normalizeLines(value).let {
            if (it.endsWith('\n')) {
                it
            } else {
                "$it\n"
            }
        }
        block(MarkdownUtil.codeblock(language, body))
    }

    fun line(value: String = "", raw: Boolean = false) = block(escapeMarkdown(value, raw))
    inline fun line(content: MarkdownScope.() -> Unit) = block(markdown(content))

    fun paragraph(value: String, raw: Boolean = false) = block(escapeMarkdown(value, raw), blankLine = true)
    inline fun paragraph(content: MarkdownScope.() -> Unit) = block(markdown(content), blankLine = true)

    fun heading(value: String, level: Int = 1, raw: Boolean = false) =
        headingContent(escapeMarkdown(value, raw), level)
    inline fun heading(level: Int = 1, content: MarkdownScope.() -> Unit) = headingContent(markdown(content), level)

    fun h1(value: String, raw: Boolean = false) = heading(value, level = 1, raw = raw)
    inline fun h1(content: MarkdownScope.() -> Unit) = heading(level = 1, content = content)

    fun h2(value: String, raw: Boolean = false) = heading(value, level = 2, raw = raw)
    inline fun h2(content: MarkdownScope.() -> Unit) = heading(level = 2, content = content)

    fun h3(value: String, raw: Boolean = false) = heading(value, level = 3, raw = raw)
    inline fun h3(content: MarkdownScope.() -> Unit) = heading(level = 3, content = content)

    fun subtext(value: String, raw: Boolean = false) = subtextContent(escapeMarkdown(value, raw))
    inline fun subtext(content: MarkdownScope.() -> Unit) = subtextContent(markdown(content))

    fun quote(value: String, raw: Boolean = false) = quoteContent(escapeMarkdown(value, raw))
    inline fun quote(content: MarkdownScope.() -> Unit) = quoteContent(markdown(content))

    /** Discord's >>> syntax quotes the rest of the message. Use quote for a bounded quote. */
    fun multilineQuote(value: String, raw: Boolean = false) = block(">>> ${escapeMarkdown(value, raw)}")
    inline fun multilineQuote(content: MarkdownScope.() -> Unit) = block(">>> ${markdown(content)}")

    inline fun bulletList(marker: Char = '-', content: MarkdownListScope.() -> Unit) {
        require(marker == '-' || marker == '*') { "Bullet markers must be '-' or '*'" }
        val rendered = MarkdownListScope(marker, null).apply(content).toString()
        if (rendered.isNotEmpty()) block(rendered)
    }

    inline fun numberedList(start: Int = 1, content: MarkdownListScope.() -> Unit) {
        require(start >= 0) { "Ordered lists must start at a nonnegative number" }
        val rendered = MarkdownListScope(null, start).apply(content).toString()
        if (rendered.isNotEmpty()) block(rendered)
    }

    fun link(
        label: String,
        url: String,
        title: String? = null,
        suppressEmbed: Boolean = true,
        raw: Boolean = false,
    ) = linkContent(escapeMarkdown(label, raw), url, title, suppressEmbed)

    inline fun link(
        url: String,
        title: String? = null,
        suppressEmbed: Boolean = true,
        label: MarkdownScope.() -> Unit,
    ) = linkContent(markdown(label), url, title, suppressEmbed)

    /** Angle brackets suppress a URL's link preview; allowed mentions are unaffected. */
    fun url(value: String, suppressEmbed: Boolean = true) {
        val destination = linkDestination(value)
        text(
            if (suppressEmbed) {
                "<$destination>"
            } else {
                destination
            },
            raw = true,
        )
    }

    fun mention(value: IMentionable) = text(value.asMention, raw = true)

    fun emoji(value: Emoji) = text(value.formatted, raw = true)
    fun emoji(unicode: String) = emoji(Emoji.fromUnicode(unicode))

    /** Supports every JDA/Discord timestamp style, including relative time and the s/S styles. */
    fun timestamp(instant: Instant, format: TimeFormat = TimeFormat.DEFAULT) = text(format.format(instant), raw = true)
    fun timestamp(epochSeconds: Long, format: TimeFormat = TimeFormat.DEFAULT) = timestamp(
        Instant.ofEpochSecond(epochSeconds),
        format,
    )
    fun guildNavigation(destination: GuildNavigation) = text("<id:${destination.token}>", raw = true)

    override fun toString(): String = output.toString()

    @PublishedApi
    internal fun inlineContent(delimiter: String, rendered: String) = text("$delimiter$rendered$delimiter", raw = true)

    @PublishedApi
    internal fun block(rendered: String, blankLine: Boolean = false) {
        if (output.isNotEmpty() && output.last() != '\n') output.append('\n')
        output.append(rendered)
        if (rendered.isEmpty() || output.last() != '\n') output.append('\n')
        if (blankLine && (output.length < 2 || output[output.length - 2] != '\n')) output.append('\n')
    }

    @PublishedApi
    internal fun headingContent(rendered: String, level: Int) {
        require(level in 1..3) { "Discord supports heading levels 1 through 3" }
        require('\n' !in rendered && '\r' !in rendered) { "Headings must be a single line" }
        block("${"#".repeat(level)} $rendered")
    }

    @PublishedApi
    internal fun subtextContent(rendered: String) = block(prefixLines(rendered, "-# "))

    @PublishedApi
    internal fun quoteContent(rendered: String) = block(prefixLines(rendered, "> "))

    @PublishedApi
    internal fun linkContent(rendered: String, url: String, title: String?, suppressEmbed: Boolean) {
        require('\n' !in rendered && '\r' !in rendered) { "Link labels must be a single line" }
        val suffix = title?.let {
            require('\n' !in it && '\r' !in it) { "Link titles must be a single line" }
            " \"${it.replace("\\", "\\\\").replace("\"", "\\\"")}\""
        }.orEmpty()
        val destination = linkDestination(url).let {
            if (suppressEmbed) {
                "<$it>"
            } else {
                it
            }
        }
        text("[$rendered]($destination$suffix)", raw = true)
    }
}

@MarkdownDsl
class MarkdownListScope @PublishedApi internal constructor(private val bullet: Char?, start: Int?) {
    private val output = StringBuilder()
    private var next = (start ?: 1).toLong()

    fun item(value: String, raw: Boolean = false) = itemContent(escapeMarkdown(value, raw))
    inline fun item(content: MarkdownScope.() -> Unit) = itemContent(markdown(content))

    @PublishedApi
    internal fun itemContent(rendered: String) {
        val marker = bullet?.let { "$it " } ?: "${next++}. "
        val lines = normalizeLines(rendered).removeSuffix("\n").split('\n')
        output.append(marker).append(lines.first()).append('\n')
        lines.drop(1).forEach { output.append(" ".repeat(marker.length)).append(it).append('\n') }
    }

    override fun toString(): String = output.toString()
}

private fun normalizeLines(value: String): String = value.replace("\r\n", "\n").replace('\r', '\n')
private fun prefixLines(value: String, prefix: String): String =
    normalizeLines(value).removeSuffix("\n").split('\n').joinToString("\n") { prefix + it }

private fun linkDestination(value: String): String {
    val uri = try {
        URI(value)
    } catch (failure: java.net.URISyntaxException) {
        throw IllegalArgumentException("Invalid link URL", failure)
    }
    require(
        uri.scheme?.lowercase() in setOf("http", "https") && !uri.rawAuthority.isNullOrBlank() &&
            value.none { it.isWhitespace() || it in "<>\\\"" },
    ) { "Links must use an absolute HTTP(S) URL" }
    return uri.toASCIIString().replace("(", "%28").replace(")", "%29")
}
