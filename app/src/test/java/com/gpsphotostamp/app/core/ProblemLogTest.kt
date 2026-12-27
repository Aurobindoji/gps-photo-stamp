package com.gpsphotostamp.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class ProblemLogTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun errorMessagesLoseEverythingPrivate() {
        fun check(expected: String, message: String) = assertEquals(expected, LogText.clean(message))
        check(
            "timeout at https://api.open-meteo.com/* now",
            "timeout at https://api.open-meteo.com/v1/forecast?latitude=28.61&longitude=77.23 now",
        )
        check("No access to content://media/* from pid=12", "No access to content://media/external/images/media/4711 from pid=12")
        check("content://nobody.here/* missing", "content://nobody.here?file=Ramesh%20Ghar.jpg missing")
        check("/storage/*: open failed: ENOENT", "/storage/emulated/0/DCIM/Ramesh Ghar/IMG 1.jpg: open failed: ENOENT")
        check("For input string: \"*\" and \"*\"", "For input string: \"28 36 46\" and \"New Delhi\"")
        check("can't find \"*\" here", "can't find 'Ramesh ka ghar' here")
        check("latitude == #, longitude == -#", "latitude == 128.6129, longitude == -77,2295")
        check("at # in *, *", "at 7JVW52GR+2V in वाराणसी, भारत")
        check("two lines", "two\n   lines")
        assertEquals(300, LogText.clean("x".repeat(5_000)).length)
    }

    @Test
    fun usefulPartsOfErrorMessagesStay() {
        for (message in listOf(
            "Unable to resolve host \"api.open-meteo.com\": No address associated with hostname",
            "CAMERA_IN_USE (4): Cannot open camera \"0\" for package 'com.example.app'",
            "HTTP 429",
        )) {
            assertEquals(message, LogText.clean(message))
        }
    }

    @Test
    fun errorsKeepKindPlaceAndCause() {
        val text = LogText.describe(IllegalStateException("outer", IOException("inner at 28.6129")), 3)
        assertTrue(text, text.startsWith("IllegalStateException: outer\n    at com.gpsphotostamp.app.core.ProblemLogTest.errorsKeep"))
        assertTrue(text, "\n  caused by IOException: inner at #\n    at " in text)
        assertEquals(6, text.lines().count { it.startsWith("    at ") })
        assertEquals("Error", LogText.brief(Error()))
    }

    @Test
    fun theLogStaysSmallAndKeepsTheNewest() {
        val book = LogBook(folder.root, maxBytes = 1_000)
        for (i in 1..500) book.add("line $i")
        val text = book.read()
        assertTrue("${text.length} letters", text.length in 1_000..2_200)
        val numbers = text.trim().lines().map { it.substringAfterLast(' ').toInt() }
        assertEquals("in order and without a gap", (numbers.first()..500).toList(), numbers)
    }

    @Test
    fun repeatedLinesAreOnlyCounted() {
        val book = LogBook(folder.root)
        repeat(20) {
            book.add("camera error")
            book.add("trying again")
        }
        assertEquals(3, book.read().trim().lines().size)
        assertTrue("38 times" in book.read())
        book.add("ready")
        val lines = book.read().trim().lines()
        assertEquals(4, lines.size)
        assertTrue("38 times" in lines[2] && lines[3].endsWith(" ready"))
    }

    @Test
    fun theLogOutlivesTheApp() {
        LogBook(folder.root).add("before")
        val next = LogBook(folder.root)
        next.add("after")
        assertEquals(listOf("before", "after"), next.read().trim().lines().map { it.substringAfterLast(' ') })
    }

    @Test
    fun aLogThatCannotBeWrittenDoesNoHarm() {
        val book = LogBook(folder.newFile())          // a file where the folder should be
        book.add("lost")
        assertFalse("lost" in book.read())
    }
}
