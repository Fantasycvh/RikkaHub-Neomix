package app.androidrik.rikkahub.ui.components.cards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardSlashParserTest {
    @Test
    fun `parses chained commands with arguments`() {
        val commands = CardSlashParser.parse("/echo hi | /getvar hp | /addvar hp 2")
        assertEquals(3, commands.size)
        assertEquals("echo", commands[0].name)
        assertEquals("hi", commands[0].argument)
        assertEquals("hp", commands[1].variableName)
        assertEquals("hp", commands[2].variableName)
        assertEquals("2", commands[2].valueExpression)
    }

    @Test
    fun `rejects more than five chained commands`() {
        val raw = (1..6).joinToString("|") { "/echo $it" }
        val error = runCatching { CardSlashParser.parse(raw) }.exceptionOrNull()
        assertTrue(error is CardSlashException)
    }

    @Test
    fun `rejects unknown commands`() {
        assertTrue(runCatching { CardSlashParser.parse("/generate hello") }.exceptionOrNull() is CardSlashException)
        assertTrue(runCatching { CardSlashParser.parse("echo") }.exceptionOrNull() is CardSlashException)
    }

    @Test
    fun `rejects invalid variable names`() {
        assertTrue(runCatching { CardSlashParser.parse("/setvar bad.name! 1") }.exceptionOrNull() is CardSlashException)
        assertTrue(runCatching { CardSlashParser.parse("/setvar x") }.exceptionOrNull() is CardSlashException)
        assertTrue(isValid("a.b-c_1"))
        assertFalse(isValid("bad name"))
    }

    @Test
    fun `send and setinput require text`() {
        assertTrue(runCatching { CardSlashParser.parse("/send") }.exceptionOrNull() is CardSlashException)
        assertTrue(runCatching { CardSlashParser.parse("/setinput   ") }.exceptionOrNull() is CardSlashException)
        assertEquals("hello world", CardSlashParser.parse("/send hello world").first().argument)
    }

    private fun isValid(name: String) = CardSlashParser.isValidVariableName(name)
}
