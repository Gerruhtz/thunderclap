package io.github.gerruhtz.thunderclap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavesTest {
    private val last = Synced("a", "a")

    @Test
    fun `a save on one side goes to the other`() {
        assertEquals(SyncStep.Upload, nextStep("a", null, null))
        assertEquals(SyncStep.Download, nextStep(null, "a", null))
    }

    @Test
    fun `only the side that changed is copied`() {
        assertEquals(SyncStep.Nothing, nextStep("a", "a", last))
        assertEquals(SyncStep.Upload, nextStep("b", "a", last))
        assertEquals(SyncStep.Download, nextStep("a", "b", last))
    }

    @Test
    fun `the user chooses when both changed, or when we never saw them the same`() {
        assertEquals(SyncStep.Ask, nextStep("b", "c", last))
        assertEquals(SyncStep.Ask, nextStep("a", "b", null))
    }

    @Test
    fun `equal saves need no copying`() {
        assertEquals(SyncStep.Remember, nextStep("a", "a", null))
        assertEquals(SyncStep.Remember, nextStep("b", "b", last))
    }

    @Test
    fun `a deleted save is not brought back, and deletes nothing`() {
        assertEquals(SyncStep.Nothing, nextStep(null, "a", last))
        assertEquals(SyncStep.Nothing, nextStep(null, "b", last))
        assertEquals(SyncStep.Nothing, nextStep("a", null, last))
        assertEquals(SyncStep.Upload, nextStep("b", null, last))
        assertEquals(SyncStep.Nothing, nextStep(null, null, last))
    }

    @Test
    fun `save names keep the game's own dots and tags`() {
        assertEquals("Dr. Mario (USA)" to ".srm", splitSaveName("Dr. Mario (USA).srm"))
        assertEquals("Game" to ".state", splitSaveName("Game.state"))
        assertEquals("Game" to ".state12", splitSaveName("Game.state12"))
        assertEquals("Game" to ".state.auto", splitSaveName("Game.state.auto"))
        assertNull(splitSaveName("Game.state1.png"))
        assertNull(splitSaveName("Game.gba"))
        assertEquals(SaveKind.State, SaveKey(1, "x", ".state.auto").kind)
    }

    @Test
    fun `two emulators never share a state on RomM`() {
        val name = remoteStateName("Game (USA).state1", SaveKey(1, "retroarch-mgba", ".state1"))
        assertEquals("Game (USA) [retroarch-mgba].state1", name)
        assertEquals(".state1", splitSaveName(name)?.second)
        assertEquals("Game [retroarch-mgba].state.auto", remoteStateName("Game.state.auto", SaveKey(1, "retroarch-mgba", ".state.auto")))
    }
}
