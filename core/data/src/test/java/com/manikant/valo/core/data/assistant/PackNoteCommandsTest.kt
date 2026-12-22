package com.manikant.valo.core.data.assistant

import com.manikant.valo.core.data.INDIA
import com.manikant.valo.domain.regions.ActiveRegions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PackNoteCommandsTest {

    @Test
    fun `the India pack's cues come last, as Hinglish and Hindi put them`() {
        val india = PackNoteCommands.command(INDIA)
        assertEquals("Ramesh ko 8000 rent hai", india.noteIn("Ramesh ko 8000 rent hai, yaad rakhna"))
        assertEquals("रमेश को 8000 किराया जाता है", india.noteIn("रमेश को 8000 किराया जाता है, याद रखना"))
        assertEquals("gym yearly hai", india.noteIn("Yaad rakhna ki gym yearly hai"))
        assertNull(india.noteIn("Kiraya kitna diya?"))
    }

    @Test
    fun `without a pack only the English cues work`() {
        val core = PackNoteCommands.command(ActiveRegions.NONE)
        assertNull(core.noteIn("Ramesh ko 8000 rent hai, yaad rakhna"))
        assertEquals("8,000 to Ramesh is rent", core.noteIn("Remember that 8,000 to Ramesh is rent"))
    }
}
