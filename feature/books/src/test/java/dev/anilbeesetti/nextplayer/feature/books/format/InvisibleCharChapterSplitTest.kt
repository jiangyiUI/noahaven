package dev.anilbeesetti.nextplayer.feature.books.format

import dev.anilbeesetti.nextplayer.core.model.ChapterNumberType
import dev.anilbeesetti.nextplayer.core.model.ChapterRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 验证零宽不可见字符（U+FEFF ZWNBSP 等）被清理后，「第N章」规则能正常分章。
 * 根因：这些字符不被 trim() / 正则 \s 识别，导致锚定正则 ^\s*第... 匹配失败。
 */
class InvisibleCharChapterSplitTest {

    private val rule = ChapterRule(
        id = "test_di_zhang",
        name = "第N章",
        prefix = "第",
        suffix = "章",
        numberType = ChapterNumberType.MIXED.storage,
    )

    @Test
    fun stripInvisibleFormatting_removesZeroWidthChars() {
        val raw = "\uFEFF第\u200B二\u200C章\u2060"
        assertEquals("第二章", TextCodec.stripInvisibleFormatting(raw))
    }

    @Test
    fun stripInvisibleFormatting_passesThroughCleanText() {
        val clean = "第一章\n正文内容"
        assertEquals(clean, TextCodec.stripInvisibleFormatting(clean))
    }

    @Test
    fun decode_stripsFeffFromText() {
        val bytes = "\uFEFF第二章".toByteArray(Charsets.UTF_8)
        assertEquals("第二章", TextCodec.decode(bytes).text)
        assertEquals("UTF-8", TextCodec.decode(bytes).charsetName)
    }

    @Test
    fun matchesLine_failsOnRawFeffButSucceedsAfterStrip() {
        val raw = "\uFEFF第二章"
        // 原始文本：FEFF 卡在行首，锚定正则匹配不到（这就是用户遇到的 bug）
        assertFalse(rule.matchesLine(raw))
        // 清理后：能正常命中
        assertTrue(rule.matchesLine(TextCodec.stripInvisibleFormatting(raw)))
    }

    @Test
    fun splitWithHeadings_findsNothingInRawFeffText() {
        val raw = "\uFEFF第一章\n正文一\n\uFEFF第二章\n正文二\n\uFEFF第三章\n正文三"
        // 不清零宽字符时，一行都匹配不到 → 返回 null，调用方会回退到硬分段
        assertNull(ChapterSplitter.splitWithHeadings(raw, listOf(rule)))
    }

    @Test
    fun splitWithHeadings_findsChaptersAfterStrippingFeff() {
        val text = TextCodec.stripInvisibleFormatting(
            "\uFEFF第一章\n正文一\n\uFEFF第二章\n正文二\n\uFEFF第三章\n正文三",
        )
        val ranges = ChapterSplitter.splitWithHeadings(text, listOf(rule))
        assertNotNull(ranges)
        assertEquals(3, ranges!!.size)
        assertEquals(listOf("第一章", "第二章", "第三章"), ranges.map { it.title })
    }

    @Test
    fun splitWithHeadings_handlesFeffBetweenPrefixAndNumber() {
        // FEFF 夹在「第」和数字中间，清理后也能匹配
        val text = TextCodec.stripInvisibleFormatting("第\uFEFF一章\n正文\n第\uFEFF二章\n正文")
        val ranges = ChapterSplitter.splitWithHeadings(text, listOf(rule))
        assertNotNull(ranges)
        assertEquals(listOf("第一章", "第二章"), ranges!!.map { it.title })
    }
}
