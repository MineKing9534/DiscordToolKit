package de.mineking.discord.test.markdown

import de.mineking.discord.markdown.escapeMarkdown
import de.mineking.discord.markdown.markdown
import net.dv8tion.jda.api.utils.MarkdownUtil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MarkdownTest {
    @Test
    fun `escaping distinguishes formatting and list markers from ordinary punctuation`() {
        assertEquals(
            "\\*\\*bold\\*\\* \\_name\\_ \\|\\|secret\\|\\| \\[link\\]\\(url\\)",
            markdown { +"**bold** _name_ ||secret|| [link](url)" },
        )
        assertEquals(
            "1\\. Literal\n  23\\. Still literal\n.mineking\nVersion 1. text",
            escapeMarkdown("1. Literal\n  23. Still literal\n.mineking\nVersion 1. text"),
        )
        assertEquals("**\\*literal\\***", markdown { bold("*literal*") })
        assertEquals(
            "***nested*** **existing**",
            markdown {
                bold { italic("nested") }
                +" "
                text("**existing**", raw = true)
            },
        )
    }

    @Test
    fun `block builders normalize line boundaries and reject multiline headings`() {
        assertEquals(
            "intro\n# Title\n-# A\n-# B\n\nParagraph\n\nEnd\n",
            markdown {
                +"intro"
                heading("Title")
                subtext("A\r\nB")
                line()
                paragraph("Paragraph")
                line("End")
            },
        )
        assertFailsWith<IllegalArgumentException> {
            markdown { heading("No", level = 4) }
        }
        assertFailsWith<IllegalArgumentException> {
            markdown { heading("Two\nlines") }
        }
        assertFailsWith<IllegalArgumentException> {
            markdown { newline(-1) }
        }
    }

    @Test
    fun `nested lists indent continuation lines across numbering width changes`() {
        assertEquals(
            "9. Nine\n10. Ten\n    - Nested\n      continued\n",
            markdown {
                numberedList(9) {
                    item("Nine")
                    item {
                        +"Ten"
                        bulletList { item("Nested\ncontinued") }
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
        assertFailsWith<IllegalArgumentException> {
            markdown { bulletList('+') { } }
        }
        assertFailsWith<IllegalArgumentException> {
            markdown { numberedList(-1) { } }
        }
    }

    @Test
    fun `quotes prefix every bounded line without consuming subsequent content`() {
        assertEquals(
            "> **First**\n> Second\nOutside\n",
            markdown {
                quote {
                    bold("First")
                    newline()
                    +"Second"
                }
                line("Outside")
            },
        )
        assertEquals(
            ">>> First\nSecond\n",
            markdown { multilineQuote("First\nSecond") },
        )
    }

    @Test
    fun `code escapes embedded delimiters and rejects fence injection through language`() {
        assertEquals(
            MarkdownUtil.monospace("a ` b"),
            markdown { code("a ` b") },
        )
        assertEquals(
            MarkdownUtil.codeblock("", "inside ``` fence\n") + "\n",
            markdown { codeBlock("inside ``` fence") },
        )
        assertFailsWith<IllegalArgumentException> {
            markdown { code("two\nlines") }
        }
        assertFailsWith<IllegalArgumentException> {
            markdown { codeBlock("body", "kotlin\n```") }
        }
    }

    @Test
    fun `links escape delimiters and reject unsafe or malformed destinations`() {
        assertEquals(
            "[\\[Label\\]](<https://example.com/a%28b%29> \"A \\\"title\\\"\")",
            markdown {
                link("[Label]", "https://example.com/a(b)", "A \"title\"")
            },
        )
        assertEquals(
            "[**Docs**](<https://example.com>)",
            markdown {
                link("https://example.com", suppressEmbed = true) { bold("Docs") }
            },
        )
        for (url in listOf(
            "javascript:alert(1)",
            "/relative",
            "https://",
            "https://example.com/\n>",
            "https://a/ b",
        )) {
            assertFailsWith<IllegalArgumentException>(url) {
                markdown { link("Bad", url) }
            }
        }
        assertFailsWith<IllegalArgumentException> {
            markdown { link("Two\nlines", "https://example.com") }
        }
        assertFailsWith<IllegalArgumentException> {
            markdown { link("Label", "https://example.com", "Bad\ntitle") }
        }
    }
}
