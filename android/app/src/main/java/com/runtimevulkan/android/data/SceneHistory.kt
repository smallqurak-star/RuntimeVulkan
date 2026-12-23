package com.runtimevulkan.android.data

import com.runtimevulkan.android.model.SceneDocument
import com.runtimevulkan.android.model.SceneObject

/** Reversible scene edits, with optional grouping for continuous interactions. */
class SceneHistory(private val capacity: Int = 80) {
    private sealed interface Command {
        fun undo(scene: SceneDocument): SceneDocument
        fun redo(scene: SceneDocument): SceneDocument
    }

    private data class AddObject(val index: Int, val item: SceneObject) : Command {
        override fun undo(scene: SceneDocument) = SceneDocument(scene.objects.filterNot { it.id == item.id })
        override fun redo(scene: SceneDocument) = insertObject(scene, index, item)
    }

    private data class RemoveObject(val index: Int, val item: SceneObject) : Command {
        override fun undo(scene: SceneDocument) = insertObject(scene, index, item)
        override fun redo(scene: SceneDocument) = SceneDocument(scene.objects.filterNot { it.id == item.id })
    }

    private data class UpdateObject(val before: SceneObject, val after: SceneObject) : Command {
        override fun undo(scene: SceneDocument) = replaceObject(scene, before)
        override fun redo(scene: SceneDocument) = replaceObject(scene, after)
    }

    private data class ReplaceScene(val before: SceneDocument, val after: SceneDocument) : Command {
        override fun undo(scene: SceneDocument) = before
        override fun redo(scene: SceneDocument) = after
    }

    private val undoCommands = mutableListOf<Command>()
    private val redoCommands = mutableListOf<Command>()
    private var transactionStart: SceneDocument? = null

    val canUndo: Boolean get() = undoCommands.isNotEmpty() || transactionStart != null
    val canRedo: Boolean get() = redoCommands.isNotEmpty() && transactionStart == null

    init {
        require(capacity > 0) { "Scene history capacity must be positive." }
    }

    fun record(before: SceneDocument, after: SceneDocument) {
        if (before == after || transactionStart != null) return
        commandBetween(before, after)?.let(::push)
    }

    fun beginTransaction(current: SceneDocument) {
        if (transactionStart == null) transactionStart = current
    }

    fun commitTransaction(current: SceneDocument) {
        val start = transactionStart ?: return
        transactionStart = null
        if (start != current) commandBetween(start, current)?.let(::push)
    }

    fun undo(current: SceneDocument): SceneDocument? {
        commitTransaction(current)
        val command = undoCommands.removeLastOrNull() ?: return null
        val restored = command.undo(current)
        redoCommands += command
        return restored
    }

    fun redo(current: SceneDocument): SceneDocument? {
        commitTransaction(current)
        val command = redoCommands.removeLastOrNull() ?: return null
        val restored = command.redo(current)
        undoCommands += command
        trimOldest()
        return restored
    }

    private fun push(command: Command) {
        undoCommands += command
        redoCommands.clear()
        trimOldest()
    }

    private fun trimOldest() {
        while (undoCommands.size > capacity) undoCommands.removeAt(0)
    }

    private fun commandBetween(before: SceneDocument, after: SceneDocument): Command? {
        val beforeById = before.objects.withIndex().associate { it.value.id to (it.index to it.value) }
        val afterById = after.objects.withIndex().associate { it.value.id to (it.index to it.value) }
        val added = afterById.keys - beforeById.keys
        val removed = beforeById.keys - afterById.keys
        if (added.size == 1 && removed.isEmpty() && after.objects.size == before.objects.size + 1) {
            val (index, item) = afterById.getValue(added.single())
            return AddObject(index, item)
        }
        if (removed.size == 1 && added.isEmpty() && before.objects.size == after.objects.size + 1) {
            val (index, item) = beforeById.getValue(removed.single())
            return RemoveObject(index, item)
        }
        if (added.isEmpty() && removed.isEmpty() && before.objects.size == after.objects.size) {
            val changedIds = beforeById.keys.filter { beforeById.getValue(it).second != afterById.getValue(it).second }
            if (changedIds.size == 1 && before.objects.map { it.id } == after.objects.map { it.id }) {
                val id = changedIds.single()
                return UpdateObject(beforeById.getValue(id).second, afterById.getValue(id).second)
            }
        }
        return ReplaceScene(before, after)
    }

}

private fun insertObject(scene: SceneDocument, index: Int, item: SceneObject): SceneDocument {
    if (scene.objects.any { it.id == item.id }) return scene
    val safeIndex = index.coerceIn(0, scene.objects.size)
    return SceneDocument(scene.objects.toMutableList().apply { add(safeIndex, item) })
}

private fun replaceObject(scene: SceneDocument, item: SceneObject): SceneDocument =
    SceneDocument(scene.objects.map { if (it.id == item.id) item else it })
