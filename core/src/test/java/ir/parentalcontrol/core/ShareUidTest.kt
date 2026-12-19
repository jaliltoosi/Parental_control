package ir.parentalcontrol.core

import ir.parentalcontrol.core.util.ShareUid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class ShareUidTest {

    @Test
    fun generate_producesValidUniqueIds() {
        val random = SecureRandom()
        val ids = HashSet<String>()
        repeat(200) {
            val uid = ShareUid.generate(random)
            assertEquals(ShareUid.LENGTH, uid.length)
            assertTrue(ShareUid.isValid(uid))
            assertTrue(uid.all { it.isLetterOrDigit() })
            ids.add(uid)
        }
        // احتمال تصادف ۲۰۰ شناسه ۸ نویسه‌ای عملاً صفر است
        assertTrue(ids.size > 195)
    }

    @Test
    fun normalize_acceptsPersianDigitsAndSeparators() {
        assertEquals("ABCD2345", ShareUid.normalize("abcd-2345"))
        assertEquals("ABCD2345", ShareUid.normalize("  ab cd 2345 "))
        assertEquals("AB23CD45", ShareUid.normalize("AB۲۳CD۴۵"))
        assertEquals("AB23CD45", ShareUid.normalize("AB٢٣CD٤٥"))
    }

    @Test
    fun isValid_rejectsAmbiguousOrWrongLength() {
        assertTrue(ShareUid.isValid("ABCD2345"))
        assertFalse(ShareUid.isValid("ABCD234"))
        assertFalse(ShareUid.isValid("ABCD23456"))
        // نویسه‌های مبهم 0/O/1/I در الفبا نیستند
        assertFalse(ShareUid.isValid("ABCD0O1I"))
        assertFalse(ShareUid.isValid("abcd2345"))
        assertFalse(ShareUid.isValid(""))
    }

    @Test
    fun format_groupsIntoTwoBlocks() {
        assertEquals("ABCD-2345", ShareUid.format("ABCD2345"))
        assertEquals("ABC", ShareUid.format("ABC"))
    }
}
