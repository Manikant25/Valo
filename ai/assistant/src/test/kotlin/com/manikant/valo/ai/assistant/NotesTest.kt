package com.manikant.valo.ai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteCommandTest {

    private val command = NoteCommand()

    @Test
    fun `a message that starts with a cue is a note, without the cue`() {
        assertEquals("8,000 to Ramesh is rent", command.noteIn("Remember that 8,000 to Ramesh is rent"))
        assertEquals("8,000 to Ramesh is rent", command.noteIn("please remember: 8,000 to Ramesh is rent."))
        assertEquals(
            "the card ending 4242 is my partner's",
            command.noteIn("Note that the card ending 4242 is my partner's"),
        )
        assertEquals("rent is paid on the 5th", command.noteIn("NOTE: rent is paid on the 5th"))
        assertEquals("gym is a yearly plan", command.noteIn("Keep in mind, gym is a yearly plan!"))
    }

    @Test
    fun `a cue at the end works too`() {
        assertEquals("8,000 to Ramesh is rent", command.noteIn("8,000 to Ramesh is rent, remember that."))
    }

    @Test
    fun `questions are never notes`() {
        assertNull(command.noteIn("Do you remember my rent?"))
        assertNull(command.noteIn("Remember what I spent in May?"))
        assertNull(command.noteIn("How much did I spend on food"))
        assertNull(command.noteIn("Notes on my spending"))
        assertNull(command.noteIn("noted"))
    }

    @Test
    fun `a cue with too little after it is not a note`() {
        assertNull(command.noteIn("Remember"))
        assertNull(command.noteIn("remember this"))
    }

    @Test
    fun `a pack's cues work in any script, first or last`() {
        val withPack = NoteCommand(listOf("yaad rakhna", "याद रखना"))
        assertEquals("Ramesh ko 8000 rent hai", withPack.noteIn("Ramesh ko 8000 rent hai, yaad rakhna"))
        assertEquals("रमेश को 8000 किराया है", withPack.noteIn("रमेश को 8000 किराया है, याद रखना।"))
        assertEquals("gym yearly hai", withPack.noteIn("yaad rakhna: gym yearly hai"))
        // The core's cues still work next to a pack's.
        assertEquals("gym is a yearly plan", withPack.noteIn("remember that gym is a yearly plan"))
    }
}

class NoteRetrievalTest {

    private val notes = listOf(
        "8,000 to Ramesh is rent",
        "The card ending 4242 is my partner's",
        "Gym is a yearly plan",
        "Ramesh is my landlord",
    )

    @Test
    fun `notes that share a word with the question are picked, most shared first, then newest`() {
        assertEquals(
            listOf("8,000 to Ramesh is rent", "Ramesh is my landlord"),
            NoteRetrieval.relevant("How much did I pay Ramesh in rent?", notes),
        )
        assertEquals(
            listOf("Ramesh is my landlord", "8,000 to Ramesh is rent"),
            NoteRetrieval.relevant("Ramesh payments", notes),
        )
    }

    @Test
    fun `question words, short words and numbers pick nothing`() {
        assertEquals(emptyList<String>(), NoteRetrieval.relevant("How much did I spend this month?", notes))
        assertEquals(emptyList<String>(), NoteRetrieval.relevant("Is 8,000 a lot?", notes))
    }

    @Test
    fun `at most three notes`() {
        val many = (1..5).map { "Gym note $it" }
        assertEquals(listOf("Gym note 5", "Gym note 4", "Gym note 3"), NoteRetrieval.relevant("gym", many))
    }
}
