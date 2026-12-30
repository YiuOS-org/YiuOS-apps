package org.yiuos.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PeopleTest {
    @Test fun keepsEverythingInAFile() {
        val one = Person(name = "Ελένη Μαρίνου", numbers = listOf(Line("+306940000000")), mails = listOf(Line("eleni@example.org", "Home")), address = "Agiou Nikolaou 12, Patras", birthday = "1990-06-03", nameDay = "--05-21", site = "example.org", note = "Blue cups\nNuts; no, really", groups = listOf("Family", "Work, old"), star = true, job = "City library", family = listOf(Line("Nikos, the tall", "Brother"), Line("Maria", "Mother")))
        assertEquals(listOf(one), Cards.read(Cards.write(listOf(one))))
        val short = Cards.read(Cards.write(listOf(one), true))[0]; assertEquals("City library", short.job); assertEquals("", short.note); assertTrue(short.family.isEmpty() && short.groups.isEmpty())
    }
    @Test fun readsTheCompanyOfOtherPhones() {
        assertEquals("City library, Books", Cards.read("BEGIN:VCARD\nVERSION:3.0\nFN:Anna\nORG:City library;Books\nCATEGORIES:Friends,Work\nEND:VCARD")[0].job)
        assertEquals(listOf("Friends", "Work"), Cards.read("BEGIN:VCARD\nFN:Anna\nCATEGORIES:Friends,Work\nEND:VCARD")[0].groups)
    }
    @Test fun carriesPictures() {
        val picture = ByteArray(300) { it.toByte() }; val one = Person(name = "Anna", numbers = listOf(Line("6900000000")), photo = Cards.asPhoto(picture))
        val text = Cards.write(listOf(one)); assertTrue(text.lines().all { it.length < 77 }); val back = Cards.read(text)[0]; assertEquals(one, back); assertTrue(picture.contentEquals(Cards.picture(back)))
        // As Android 4 and Nokia wrote it. A link is no picture.
        assertTrue(picture.contentEquals(Cards.picture(Cards.read("BEGIN:VCARD\nVERSION:2.1\nFN:Anna\nPHOTO;ENCODING=BASE64;JPEG:${java.util.Base64.getEncoder().encodeToString(picture)}\n\nEND:VCARD")[0])))
        assertEquals("", Cards.read("BEGIN:VCARD\nFN:Anna\nPHOTO;VALUE=uri:https://example.org/a.jpg\nEND:VCARD")[0].photo); assertNull(Cards.picture(Person(photo = "content://x")))
    }
    @Test fun knowsTheFirstGroup() { assertEquals("Family", Person(groups = listOf("Family", "Work")).group); assertEquals("", Person().group) }
    @Test fun knowsNameDays() { assertEquals("2027-01-07", "${NameDays.on("Ioannis Vlachos", 2027)}"); assertNull(NameDays.on("Wolfgang", 2026)) }
    @Test fun opensOnlyForYiuos() { assertTrue(Doors.friend(org.robolectric.RuntimeEnvironment.getApplication(), android.os.Process.myUid())); assertEquals(false, Doors.friend(org.robolectric.RuntimeEnvironment.getApplication(), 10_999)) }
}
