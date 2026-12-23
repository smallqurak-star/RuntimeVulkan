package com.runtimevulkan.android.data

import com.runtimevulkan.android.model.SceneDocument
import com.runtimevulkan.android.model.SceneAnimation
import com.runtimevulkan.android.model.SceneAudioEmitter
import com.runtimevulkan.android.model.SceneObject
import com.runtimevulkan.android.model.SceneVectorKey
import java.util.Locale

object SceneCodec {
    const val CURRENT_VERSION = 3

    fun encode(scene: SceneDocument): ByteArray {
        val objectIds = mutableSetOf<String>()
        val output = StringBuilder("RUNTIME_SCENE $CURRENT_VERSION\n")
        for (item in scene.objects) {
            require('\n' !in item.name && '\r' !in item.name) { "Object names cannot contain line breaks." }
            require(isPersistentId(item.id) && objectIds.add(item.id)) { "Scene object IDs must be unique canonical UUIDs." }
            require(item.values().all(Float::isFinite)) { "Scene object '${item.name}' contains a non-finite value." }
            if (item.hasCamera) {
                require(item.cameraFov > 0f && item.cameraFov < Math.PI.toFloat() && item.cameraAspect > 0f && item.cameraNear > 0f && item.cameraFar > item.cameraNear) {
                    "Camera on '${item.name}' contains invalid values."
                }
            }
            item.boxCollider?.let { size -> require(listOf(size.first, size.second, size.third).all { it >= 0f }) { "Box collider on '${item.name}' has a negative size." } }
            item.sphereColliderRadius?.let { require(it >= 0f) { "Sphere collider on '${item.name}' has a negative radius." } }
            item.animator?.let { validateAnimation(item.name, it) }
            item.audioEmitter?.let { require(it.gain >= 0f) { "Audio emitter on '${item.name}' has a negative gain." } }
            val componentCount = (if (item.hasTransform) 1 else 0) +
                (if (item.hasCamera) 1 else 0) +
                (if (item.primitive != null) 1 else 0) +
                (if (item.boxCollider != null) 1 else 0) +
                (if (item.sphereColliderRadius != null) 1 else 0) +
                (if (item.rigidbodyMass != null) 1 else 0) +
                (if (item.animator != null) 1 else 0) +
                (if (item.audioEmitter != null) 1 else 0) + item.extras.size
            require(componentCount <= 64) { "Object '${item.name}' contains too many component records." }
            output.append("OBJECT ").append(quote(item.name)).append(' ').append(quote(item.id)).append(' ').append(componentCount).append('\n')
            if (item.hasTransform) {
                output.append("TRANSFORM ").append(listOf(item.x, item.y, item.z, item.rotationX, item.rotationY, item.rotationZ, item.scaleX, item.scaleY, item.scaleZ).joinToString(" ") { it.toString() }).append('\n')
            }
            if (item.hasCamera) {
                output.append("CAMERA ").append(listOf(item.cameraFov, item.cameraAspect, item.cameraNear, item.cameraFar).joinToString(" ") { it.toString() }).append('\n')
            }
            item.primitive?.let { primitive ->
                require(primitive in 0..3) { "Unsupported built-in mesh primitive $primitive." }
                output.append("MESH ").append(primitive).append(' ').append(if (item.visible) 1 else 0).append('\n')
            }
            item.boxCollider?.let { (x, y, z) ->
                output.append("BOX_COLLIDER ").append(listOf(x, y, z).joinToString(" ") { it.toString() })
                    .append(' ').append(if (item.boxColliderEnabled) 1 else 0)
                    .append(' ').append(if (item.boxColliderTrigger) 1 else 0).append('\n')
            }
            item.sphereColliderRadius?.let { radius ->
                output.append("SPHERE_COLLIDER ").append(radius).append(' ')
                    .append(if (item.sphereColliderEnabled) 1 else 0).append(' ')
                    .append(if (item.sphereColliderTrigger) 1 else 0).append('\n')
            }
            item.rigidbodyMass?.let { mass ->
                require(mass > 0f && mass.isFinite()) { "Rigidbody mass must be positive." }
                output.append("RIGIDBODY ").append(listOf(item.rigidbodyVelocityX, item.rigidbodyVelocityY, item.rigidbodyVelocityZ).joinToString(" ") { it.toString() })
                    .append(' ').append(mass).append(' ').append(if (item.rigidbodyStatic) 1 else 0).append('\n')
            }
            item.animator?.let { animation ->
                output.append("ANIMATOR ").append(animation.timeSeconds).append(' ')
                    .append(animation.durationSeconds).append(' ')
                    .append(if (animation.playing) 1 else 0).append(' ')
                    .append(if (animation.looping) 1 else 0)
                appendTrack(output, animation.position)
                appendTrack(output, animation.rotation)
                appendTrack(output, animation.scale)
                output.append('\n')
            }
            item.audioEmitter?.let { audio ->
                output.append("AUDIO ").append(audio.gain).append(' ')
                    .append(if (audio.playOnCreate) 1 else 0).append('\n')
            }
            item.extras.forEach { line ->
                require('\n' !in line && '\r' !in line) { "Component records must fit on one line." }
                output.append(line).append('\n')
            }
        }
        return output.toString().toByteArray(Charsets.UTF_8)
    }

    fun decode(bytes: ByteArray): SceneDocument {
        val lines = bytes.toString(Charsets.UTF_8).lineSequence().toList()
        require(lines.isNotEmpty()) { "Scene file is empty." }
        val header = lines.first().trim().split(Regex("\\s+"))
        require(header.size == 2 && header[0] == "RUNTIME_SCENE") { "Invalid scene header." }
        val version = header[1].toIntOrNull() ?: error("Invalid scene schema version.")
        return when (version) {
            1 -> decodeV1(lines.drop(1))
            2 -> decodeRecords(lines.drop(1), hasPersistentIds = false)
            CURRENT_VERSION -> decodeRecords(lines.drop(1), hasPersistentIds = true)
            else -> error("Unsupported scene schema version $version.")
        }
    }

    private fun decodeRecords(lines: List<String>, hasPersistentIds: Boolean): SceneDocument {
        val result = mutableListOf<SceneObject>()
        val objectIds = mutableSetOf<String>()
        var index = 0
        while (index < lines.size) {
            val line = lines[index++].trimEnd('\r')
            if (line.isBlank()) continue
            val header = parseObjectHeader(line, hasPersistentIds) ?: error("Invalid object record at line ${index + 1}.")
            val (name, persistentId, count) = header
            require(count in 0..64) { "Object '$name' has an invalid component count." }
            val objectId = persistentId ?: java.util.UUID.randomUUID().toString()
            require(isPersistentId(objectId) && objectIds.add(objectId)) { "Object '$name' has an invalid or duplicate persistent ID." }
            var item = SceneObject(id = objectId, name = name, hasTransform = false, primitive = null)
            repeat(count) {
                require(index < lines.size) { "Object '$name' has a missing component record." }
                val componentLine = lines[index++].trimEnd('\r')
                require(componentLine.isNotBlank()) { "Object '$name' has an empty component record." }
                val fields = componentLine.trim().split(Regex("\\s+"))
                when (fields.first()) {
                    "TRANSFORM" -> {
                        require(fields.size == 10 && !item.hasTransform) { "Invalid or duplicate transform on '$name'." }
                        val values = fields.drop(1).map(::parseFloat)
                        item = item.copy(hasTransform = true, x = values[0], y = values[1], z = values[2], rotationX = values[3], rotationY = values[4], rotationZ = values[5], scaleX = values[6], scaleY = values[7], scaleZ = values[8])
                    }
                    "CAMERA" -> {
                        require(fields.size == 5 && !item.hasCamera) { "Invalid or duplicate camera on '$name'." }
                        val values = fields.drop(1).map(::parseFloat)
                        require(values[0] > 0f && values[0] < Math.PI.toFloat() && values[1] > 0f && values[2] > 0f && values[3] > values[2]) { "Invalid camera on '$name'." }
                        item = item.copy(hasCamera = true, cameraFov = values[0], cameraAspect = values[1], cameraNear = values[2], cameraFar = values[3])
                    }
                    "MESH" -> {
                        require(fields.size == 3 && item.primitive == null) { "Invalid or duplicate mesh on '$name'." }
                        val primitive = fields[1].toIntOrNull() ?: error("Invalid mesh primitive on '$name'.")
                        require(primitive in 0..3 && fields[2] in setOf("0", "1")) { "Invalid mesh record on '$name'." }
                        item = item.copy(primitive = primitive, visible = fields[2] == "1")
                    }
                    "BOX_COLLIDER" -> {
                        require(fields.size == 6 && item.boxCollider == null) { "Invalid or duplicate box collider on '$name'." }
                        val size = fields.slice(1..3).map(::parseFloat)
                        require(size.all { it >= 0f } && fields[4] in setOf("0", "1") && fields[5] in setOf("0", "1")) { "Invalid box collider on '$name'." }
                        item = item.copy(boxCollider = Triple(size[0], size[1], size[2]), boxColliderEnabled = fields[4] == "1", boxColliderTrigger = fields[5] == "1")
                    }
                    "SPHERE_COLLIDER" -> {
                        require(fields.size == 4 && item.sphereColliderRadius == null) { "Invalid or duplicate sphere collider on '$name'." }
                        val radius = parseFloat(fields[1])
                        require(radius >= 0f && fields[2] in setOf("0", "1") && fields[3] in setOf("0", "1")) { "Invalid sphere collider on '$name'." }
                        item = item.copy(sphereColliderRadius = radius, sphereColliderEnabled = fields[2] == "1", sphereColliderTrigger = fields[3] == "1")
                    }
                    "RIGIDBODY" -> {
                        require(fields.size == 6 && item.rigidbodyMass == null) { "Invalid or duplicate rigidbody on '$name'." }
                        val velocity = fields.slice(1..3).map(::parseFloat)
                        val mass = parseFloat(fields[4])
                        require(mass > 0f && fields[5] in setOf("0", "1")) { "Invalid rigidbody on '$name'." }
                        item = item.copy(rigidbodyMass = mass, rigidbodyVelocityX = velocity[0], rigidbodyVelocityY = velocity[1], rigidbodyVelocityZ = velocity[2], rigidbodyStatic = fields[5] == "1")
                    }
                    "ANIMATOR" -> {
                        require(item.animator == null) { "Duplicate animator on '$name'." }
                        item = item.copy(animator = parseAnimation(fields, name))
                    }
                    "AUDIO" -> {
                        require(fields.size == 3 && item.audioEmitter == null) { "Invalid or duplicate audio emitter on '$name'." }
                        val gain = parseFloat(fields[1])
                        require(gain >= 0f && fields[2] in setOf("0", "1")) { "Invalid audio emitter on '$name'." }
                        item = item.copy(audioEmitter = SceneAudioEmitter(gain, fields[2] == "1"))
                    }
                    else -> item = item.copy(extras = item.extras + componentLine)
                }
            }
            result += item
        }
        return SceneDocument(result)
    }

    private fun decodeV1(lines: List<String>): SceneDocument {
        val content = lines.joinToString(" ").trim()
        if (content.isBlank()) return SceneDocument()
        val tokens = Regex("\"((?:\\\\.|[^\"])*)\"|(\\S+)").findAll(content).map { it.groups[1]?.value?.replace("\\\"", "\"")?.replace("\\\\", "\\") ?: it.groups[2]!!.value }.toList()
        val result = mutableListOf<SceneObject>()
        var i = 0
        while (i < tokens.size) {
            require(tokens[i++] == "OBJECT" && i + 1 < tokens.size) { "Invalid version 1 object record." }
            val name = tokens[i++]
            val hasTransform = tokens[i++].toIntOrNull() ?: error("Invalid version 1 transform flag.")
            require(hasTransform in 0..1) { "Invalid version 1 transform flag." }
            var item = SceneObject(name = name, hasTransform = hasTransform == 1, primitive = null)
            if (hasTransform == 1) {
                require(i + 8 < tokens.size) { "Truncated version 1 transform." }
                val values = tokens.subList(i, i + 9).map(::parseFloat)
                i += 9
                item = item.copy(x = values[0], y = values[1], z = values[2], rotationX = values[3], rotationY = values[4], rotationZ = values[5], scaleX = values[6], scaleY = values[7], scaleZ = values[8])
            }
            require(i < tokens.size) { "Truncated version 1 mesh flag." }
            val hasMesh = tokens[i++].toIntOrNull() ?: error("Invalid version 1 mesh flag.")
            require(hasMesh in 0..1) { "Invalid version 1 mesh flag." }
            if (hasMesh == 1) {
                require(i + 1 < tokens.size) { "Truncated version 1 mesh record." }
                val primitive = tokens[i++].toIntOrNull() ?: error("Invalid version 1 mesh primitive.")
                val visible = tokens[i++] == "1"
                item = item.copy(primitive = primitive, visible = visible)
            }
            result += item
        }
        return SceneDocument(result)
    }

    private fun parseObjectHeader(line: String, hasPersistentId: Boolean): Triple<String, String?, Int>? {
        val regex = if (hasPersistentId) {
            Regex("^OBJECT\\s+\"((?:\\\\.|[^\"])*)\"\\s+\"((?:\\\\.|[^\"])*)\"\\s+(\\d+)\\s*$")
        } else {
            Regex("^OBJECT\\s+\"((?:\\\\.|[^\"])*)\"\\s+(\\d+)\\s*$")
        }
        val match = regex.matchEntire(line) ?: return null
        val name = match.groupValues[1].replace("\\\"", "\"").replace("\\\\", "\\")
        return if (hasPersistentId) {
            val id = match.groupValues[2].replace("\\\"", "\"").replace("\\\\", "\\")
            Triple(name, id, match.groupValues[3].toInt())
        } else {
            Triple(name, null, match.groupValues[2].toInt())
        }
    }

    private fun isPersistentId(value: String): Boolean = runCatching {
        java.util.UUID.fromString(value).toString() == value
    }.getOrDefault(false)

    private fun quote(value: String): String = "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""

    private fun parseFloat(value: String): Float {
        val parsed = value.toFloatOrNull() ?: error("Invalid number '$value'.")
        require(parsed.isFinite()) { "Non-finite values are not supported." }
        return parsed
    }

    private fun SceneObject.values(): List<Float> = buildList {
        addAll(listOf(x, y, z, rotationX, rotationY, rotationZ, scaleX, scaleY, scaleZ, cameraFov, cameraAspect, cameraNear, cameraFar, rigidbodyVelocityX, rigidbodyVelocityY, rigidbodyVelocityZ))
        sphereColliderRadius?.let(::add)
        rigidbodyMass?.let(::add)
        animator?.let { animation ->
            add(animation.timeSeconds)
            add(animation.durationSeconds)
            (animation.position + animation.rotation + animation.scale).forEach { key ->
                add(key.timeSeconds); add(key.x); add(key.y); add(key.z)
            }
        }
        audioEmitter?.let { add(it.gain) }
    }

    private fun parseAnimation(fields: List<String>, name: String): SceneAnimation {
        require(fields.size >= 8) { "Invalid animator on '$name'." }
        val time = parseFloat(fields[1])
        val duration = parseFloat(fields[2])
        require(duration > 0f && time >= 0f && fields[3] in setOf("0", "1") && fields[4] in setOf("0", "1")) {
            "Invalid animator on '$name'."
        }
        var index = 5
        fun readTrack(): List<SceneVectorKey> {
            require(index < fields.size) { "Truncated animator track on '$name'." }
            val count = fields[index++].toIntOrNull() ?: error("Invalid animator track count on '$name'.")
            require(count in 0..65_536 && fields.size - index >= count * 4) { "Invalid animator track length on '$name'." }
            val keys = buildList {
                repeat(count) {
                    add(SceneVectorKey(parseFloat(fields[index++]), parseFloat(fields[index++]), parseFloat(fields[index++]), parseFloat(fields[index++])))
                }
            }
            require(keys.zipWithNext().all { (a, b) -> b.timeSeconds > a.timeSeconds } && keys.all { it.timeSeconds in 0f..duration }) {
                "Invalid animator key times on '$name'."
            }
            return keys
        }
        val position = readTrack()
        val rotation = readTrack()
        val scale = readTrack()
        require(index == fields.size) { "Unexpected animator fields on '$name'." }
        return SceneAnimation(time, duration, fields[3] == "1", fields[4] == "1", position, rotation, scale)
    }

    private fun validateAnimation(name: String, animation: SceneAnimation) {
        require(animation.durationSeconds > 0f && animation.durationSeconds.isFinite() && animation.timeSeconds >= 0f && animation.timeSeconds.isFinite()) {
            "Animator on '$name' has invalid duration or time."
        }
        listOf(animation.position, animation.rotation, animation.scale).forEach { track ->
            require(track.size <= 65_536 && track.all { key ->
                key.timeSeconds.isFinite() && key.timeSeconds in 0f..animation.durationSeconds &&
                    key.x.isFinite() && key.y.isFinite() && key.z.isFinite()
            } && track.zipWithNext().all { (a, b) -> b.timeSeconds > a.timeSeconds }) {
                "Animator on '$name' has invalid key data."
            }
        }
    }

    private fun appendTrack(output: StringBuilder, keys: List<SceneVectorKey>) {
        output.append(' ').append(keys.size)
        keys.forEach { key ->
            output.append(' ').append(key.timeSeconds).append(' ').append(key.x).append(' ').append(key.y).append(' ').append(key.z)
        }
    }
}
