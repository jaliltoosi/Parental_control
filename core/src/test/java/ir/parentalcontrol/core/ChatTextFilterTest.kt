package ir.parentalcontrol.core

import ir.parentalcontrol.core.util.ChatTextFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatTextFilterTest {

    @Test
    fun filtersUiNoise() {
        assertTrue(ChatTextFilter.isNoise("ارسال"))
        assertTrue(ChatTextFilter.isNoise("پیام جدید"))
        assertTrue(ChatTextFilter.isNoise("search"))
        assertTrue(ChatTextFilter.isNoise("12:45"))
        assertTrue(ChatTextFilter.isNoise("۱۴۰۵/۰۹/۱۲"))
        assertTrue(ChatTextFilter.isNoise("12"))
        assertTrue(ChatTextFilter.isNoise("..."))
        assertFalse(ChatTextFilter.isNoise("سلام، حالت چطوره؟"))
        assertFalse(ChatTextFilter.isNoise("فردا ساعت ۵ می‌بینمت"))
        assertFalse(ChatTextFilter.isNoise("hello how are you"))
    }

    @Test
    fun recognizesMessageAndSearchTexts() {
        assertTrue(ChatTextFilter.isMessageText("سلام خوبی؟"))
        assertFalse(ChatTextFilter.isMessageText(" "))
        assertTrue(ChatTextFilter.isSearchQuery("کانال آموزشی"))
        assertTrue(ChatTextFilter.isSearchQuery("kotlin"))
        assertFalse(ChatTextFilter.isSearchQuery("a"))
        assertFalse(ChatTextFilter.isSearchQuery("search"))
    }

    @Test
    fun normalizesPersianVariantsAndWhitespace() {
        assertEquals(
            ChatTextFilter.normalize("سلام  خوبي"),
            ChatTextFilter.normalize("سلام خوبی")
        )
        assertEquals("سلام خوبی", ChatTextFilter.normalize(" سلام\nخوبی "))
        assertEquals("سلام خوبی", ChatTextFilter.clean("  سلام   خوبی  "))
    }

    @Test
    fun detectsSearchFields() {
        assertTrue(ChatTextFilter.isSearchField("search_input", null, null))
        assertTrue(ChatTextFilter.isSearchField(null, "جست‌وجو در پیام‌ها", null))
        assertTrue(ChatTextFilter.isSearchField(null, null, "Search"))
        assertFalse(ChatTextFilter.isSearchField("etMessage", null, "پیام خود را بنویسید"))
        assertFalse(ChatTextFilter.isSearchField("message_input", "پیام", "پیام خود را بنویسید"))
        assertFalse(ChatTextFilter.isSearchField(null, null, null))
    }
}
