package de.mineking.discord.test.markdown

import de.mineking.discord.markdown.GuildNavigation
import de.mineking.discord.markdown.escapeMarkdown
import de.mineking.discord.markdown.markdown
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import net.dv8tion.jda.api.entities.UserSnowflake
import net.dv8tion.jda.api.entities.emoji.Emoji
import net.dv8tion.jda.api.utils.MarkdownUtil
import net.dv8tion.jda.api.utils.TimeFormat
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.milliseconds

class MarkdownTest {
    @Test
    fun `literal strings escape punctuation and raw preserves existing markdown`() {
        assertEquals(
            "\\*\\*bold\\*\\* \\_name\\_ \\|\\|secret\\|\\| \\[link\\]\\(url\\)",
            markdown { +"**bold** _name_ ||secret|| [link](url)" },
        )
        assertEquals("\\\\\\`\\~\\>\\<\\#\\-+.!", escapeMarkdown("\\`~><#-+.!"))
        assertEquals("**existing**", markdown { raw("**existing**") })
        assertEquals("@everyone", markdown { +"@everyone" })
    }

    @Test
    fun `raw flags preserve markdown in string arguments`() {
        assertEquals("**existing**", markdown { text("**existing**", raw = true) })
        assertEquals("***bold***", markdown { bold("*bold*", raw = true) })
        assertEquals("***italic***", markdown { italic("**italic**", raw = true) })
        assertEquals("__**under**__", markdown { underline("**under**", raw = true) })
        assertEquals("~~**strike**~~", markdown { strikethrough("**strike**", raw = true) })
        assertEquals("||**spoiler**||", markdown { spoiler("**spoiler**", raw = true) })
        assertEquals("**line**\n", markdown { line("**line**", raw = true) })
        assertEquals("**paragraph**\n\n", markdown { paragraph("**paragraph**", raw = true) })
        assertEquals("# **heading**\n", markdown { heading("**heading**", raw = true) })
        assertEquals("# **h1**\n## **h2**\n### **h3**\n", markdown {
            h1("**h1**", raw = true)
            h2("**h2**", raw = true)
            h3("**h3**", raw = true)
        })
        assertEquals("-# **subtext**\n", markdown { subtext("**subtext**", raw = true) })
        assertEquals("> **quote**\n>>> **multiline**\n", markdown {
            quote("**quote**", raw = true)
            multilineQuote("**multiline**", raw = true)
        })
        assertEquals("[**label**](https://example.com)", markdown {
            link("**label**", "https://example.com", raw = true)
        })
        assertEquals("- **item**\n", markdown { bulletList { item("**item**", raw = true) } })
    }

    @Test
    fun `ordinary punctuation stays literal in text and link labels`() {
        assertEquals(".mineking says hello! 1 + 2 = 3.", markdown { +".mineking says hello! 1 + 2 = 3." })
        assertEquals(
            "1\\. Literal\n  23\\. Still literal\n.mineking\nVersion 1. text",
            escapeMarkdown("1. Literal\n  23. Still literal\n.mineking\nVersion 1. text"),
        )
        assertEquals("[.mineking](https://example.com)", markdown { link(".mineking", "https://example.com") })
        assertEquals("[.mineking](https://example.com)", markdown { link("https://example.com") { +".mineking" } })
    }

    @Test
    fun `all inline styles support both literal and nested content`() {
        assertEquals(
            "**bold***italic*__under__~~old~~||secret||",
            markdown {
                bold("bold")
                italic("italic")
                underline("under")
                strikethrough("old")
                spoiler("secret")
            },
        )
        assertEquals(
            "**bold *italic* __under__ ~~old~~ ||secret||**",
            markdown {
                bold {
                    +"bold "
                    italic { +"italic" }
                    +" "
                    underline { +"under" }
                    +" "
                    strikethrough { +"old" }
                    +" "
                    spoiler { +"secret" }
                }
            },
        )
        assertEquals("**\\*literal\\***", markdown { bold("*literal*") })
        assertEquals("***both***", markdown { italic { bold("both") } })
    }

    @Test
    fun `headings subtext and paragraphs manage line boundaries`() {
        assertEquals(
            "intro\n# Title\n## Second\n### **Third**\n-# Small\n-# Another\n\nParagraph\n\nEnd\n",
            markdown {
                +"intro"
                heading("Title")
                heading("Second", level = 2)
                heading(3) { bold("Third") }
                subtext { +"Small\nAnother" }
                line()
                paragraph { +"Paragraph" }
                line { +"End" }
            },
        )
        assertEquals("-# A\n-# B\n", markdown { subtext("A\r\nB") })
        assertEquals(
            "A\n\nB\n",
            markdown {
                paragraph("A")
                line("B")
            },
        )
        assertEquals("\n\n", markdown { newline(2) })
        assertFailsWith<IllegalArgumentException> { markdown { heading("No", level = 4) } }
        assertFailsWith<IllegalArgumentException> { markdown { heading("Two\nlines") } }
        assertFailsWith<IllegalArgumentException> { markdown { newline(-1) } }
    }

    @Test
    fun `bounded and remainder quotes retain nested formatting`() {
        assertEquals(
            "> First\n> Second\nOutside\n",
            markdown {
                quote("First\nSecond")
                line("Outside")
            },
        )
        assertEquals(
            "> **Bold**\n> *Italic*\n",
            markdown {
                quote {
                    bold("Bold")
                    newline()
                    italic("Italic")
                }
            },
        )
        assertEquals(">>> First\nSecond\n", markdown { multilineQuote("First\nSecond") })
        assertEquals(">>> **Bold**\n", markdown { multilineQuote { bold("Bold") } })
    }

    @Test
    fun `lists support nesting continuation lines and nondefault numbering`() {
        assertEquals(
            "- First\n- **Parent**\n  3. Child\n     continued\n  4. Next\n- Last\n",
            markdown {
                bulletList {
                    item("First")
                    item {
                        bold("Parent")
                        numberedList(start = 3) {
                            item("Child\ncontinued")
                            item("Next")
                        }
                    }
                    item("Last")
                }
            },
        )
        assertEquals(
            "* One\n* Two\n",
            markdown {
                bulletList('*') {
                    item("One")
                    item("Two")
                }
            },
        )
        assertEquals(
            "9. Nine\n10. Ten\n    - Nested\n",
            markdown {
                numberedList(9) {
                    item("Nine")
                    item {
                        +"Ten"
                        bulletList { item("Nested") }
                    }
                }
            },
        )
        assertEquals(
            "",
            markdown {
                bulletList { }
                numberedList { }
            },
        )
        assertEquals("0. Zero\n", markdown { numberedList(0) { item("Zero") } })
        assertFailsWith<IllegalArgumentException> { markdown { bulletList('+') { } } }
        assertFailsWith<IllegalArgumentException> { markdown { numberedList(-1) { } } }
    }

    @Test
    fun `code remains literal and uses JDA delimiter escaping`() {
        assertEquals("`a * b`", markdown { code("a * b") })
        assertEquals(MarkdownUtil.monospace("a ` b"), markdown { code("a ` b") })
        assertEquals("```kotlin\nval x = 1\n```\n", markdown { codeBlock("val x = 1", language = "kotlin") })
        assertEquals("```\n*literal*\n```\n", markdown { codeBlock("*literal*\n") })
        assertEquals("```ansi\n\u001B[31mred\u001B[0m\n```\n", markdown { codeBlock("\u001B[31mred\u001B[0m", "ansi") })
        assertEquals(
            MarkdownUtil.codeblock("", "inside ``` fence\n") + "\n",
            markdown { codeBlock("inside ``` fence") },
        )
        assertFailsWith<IllegalArgumentException> { markdown { code("two\nlines") } }
        assertFailsWith<IllegalArgumentException> { markdown { codeBlock("body", "kotlin\n```") } }
    }

    @Test
    fun `links escape labels destinations and hover titles without escaping nested formatting`() {
        assertEquals(
            "[\\[Label\\]](https://example.com/a%28b%29 \"A \\\"title\\\"\")",
            markdown {
                link("[Label]", "https://example.com/a(b)", "A \"title\"")
            },
        )
        assertEquals("[**Docs**](https://example.com)", markdown { link("https://example.com") { bold("Docs") } })
        assertEquals(
            "https://example.com <https://example.com>",
            markdown {
                url("https://example.com")
                +" "
                url("https://example.com", suppressEmbed = true)
            },
        )
        assertEquals(
            "[Docs](<https://example.com>)",
            markdown {
                link("Docs", "https://example.com", suppressEmbed = true)
            },
        )
        assertEquals(
            "[**Docs**](<https://example.com>)",
            markdown {
                link("https://example.com", suppressEmbed = true) { bold("Docs") }
            },
        )
        for (url in listOf("javascript:alert(1)", "/relative", "https://", "https://example.com/\n>", "https://a/ b")) {
            assertFailsWith<IllegalArgumentException>(url) { markdown { link("Bad", url) } }
        }
        assertFailsWith<IllegalArgumentException> { markdown { link("Two\nlines", "https://example.com") } }
        assertFailsWith<IllegalArgumentException> { markdown { link("Label", "https://example.com", "Bad\ntitle") } }
    }

    @Test
    fun `mention emoji and guild navigation emit Discord tokens`() {
        assertEquals(
            "<@42> <:wave:46> <a:dance:47> 🔥",
            markdown {
                mention(UserSnowflake.fromId(42))
                +" "
                customEmoji("wave", 46)
                +" "
                customEmoji("dance", 47, animated = true)
                +" "
                emoji("🔥")
            },
        )
        val custom = Emoji.fromCustom("wave", 42, false)
        assertEquals(
            "<:wave:42> <:wave:42>",
            markdown {
                emoji(custom)
                +" "
                mention(custom)
            },
        )
        assertEquals(
            "<id:customize><id:browse><id:guide>",
            markdown {
                GuildNavigation.entries.forEach { guildNavigation(it) }
            },
        )
        assertFailsWith<IllegalArgumentException> { markdown { customEmoji("bad:name", 1) } }
    }

    @Test
    fun `timestamps support all Discord styles and epoch arguments are seconds`() {
        val instant = Instant.ofEpochSecond(1_700_000_000)
        for (format in TimeFormat.entries) {
            assertEquals(format.format(instant), markdown { timestamp(instant, format) })
            assertEquals(format.format(instant), markdown { timestamp(instant.epochSecond, format) })
        }
        assertEquals("<t:1700000000:R>", markdown { timestamp(instant, TimeFormat.RELATIVE) })
    }

    @Test
    fun `inline builders allow suspending work inside nested formatting and list items`() = runTest {
        assertEquals(
            "**Loaded**\n- *Item*\n",
            markdown {
                bold {
                    delay(1.milliseconds)
                    +"Loaded"
                }
                bulletList {
                    item {
                        italic {
                            delay(1.milliseconds)
                            +"Item"
                        }
                    }
                }
            },
        )
    }
}
