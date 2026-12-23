package com.runtimevulkan.android.data

import com.runtimevulkan.android.model.SceneDocument
import com.runtimevulkan.android.model.SceneObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneHistoryTest {
    @Test
    fun objectPropertyUpdateCanBeUndoneAndRedone() {
        val original = SceneObject(id = "a", name = "Cube")
        val changed = original.copy(x = 3f)
        val history = SceneHistory()
        history.record(SceneDocument(listOf(original)), SceneDocument(listOf(changed)))

        assertEquals(original, history.undo(SceneDocument(listOf(changed)))?.objects?.single())
        assertEquals(changed, history.redo(SceneDocument(listOf(original)))?.objects?.single())
    }

    @Test
    fun removeUndoRestoresTheOriginalIndexAndIdentity() {
        val first = SceneObject(id = "a", name = "A")
        val removed = SceneObject(id = "b", name = "B")
        val last = SceneObject(id = "c", name = "C")
        val before = SceneDocument(listOf(first, removed, last))
        val after = SceneDocument(listOf(first, last))
        val history = SceneHistory()
        history.record(before, after)

        assertEquals(before, history.undo(after))
        assertEquals(after, history.redo(before))
    }

    @Test
    fun continuousTransformTransactionCreatesOneUndoStep() {
        val original = SceneObject(id = "a", name = "Cube")
        val initial = SceneDocument(listOf(original))
        val history = SceneHistory()
        history.beginTransaction(initial)
        val moved = SceneDocument(listOf(original.copy(x = 1f)))
        val movedAgain = SceneDocument(listOf(original.copy(x = 2f)))
        history.record(initial, moved)
        history.record(moved, movedAgain)
        history.commitTransaction(movedAgain)

        assertEquals(initial, history.undo(movedAgain))
        assertFalse(history.canUndo)
        assertEquals(movedAgain, history.redo(initial))
    }

    @Test
    fun noOpDoesNotEnterHistoryAndNewEditClearsRedoBranch() {
        val original = SceneObject(id = "a", name = "Cube")
        val initial = SceneDocument(listOf(original))
        val first = SceneDocument(listOf(original.copy(x = 1f)))
        val second = SceneDocument(listOf(original.copy(x = 2f)))
        val history = SceneHistory()
        history.record(initial, initial)
        assertFalse(history.canUndo)

        history.record(initial, first)
        assertEquals(initial, history.undo(first))
        history.record(initial, second)
        assertFalse(history.canRedo)
        assertEquals(initial, history.undo(second))
        assertNull(history.undo(initial))
    }

    @Test
    fun historyHonorsCapacity() {
        val item = SceneObject(id = "a", name = "Cube")
        val history = SceneHistory(capacity = 2)
        var scene = SceneDocument(listOf(item))
        repeat(3) { index ->
            val next = SceneDocument(listOf(item.copy(x = (index + 1).toFloat())))
            history.record(scene, next)
            scene = next
        }

        assertNotNullScene(history.undo(scene), expectedX = 2f)
        assertNotNullScene(history.undo(SceneDocument(listOf(item.copy(x = 2f)))), expectedX = 1f)
        assertNull(history.undo(SceneDocument(listOf(item.copy(x = 1f)))))
    }

    private fun assertNotNullScene(scene: SceneDocument?, expectedX: Float) {
        assertTrue(scene != null)
        assertEquals(expectedX, scene!!.objects.single().x, 0f)
    }
}
