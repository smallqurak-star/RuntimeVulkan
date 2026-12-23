package com.runtimevulkan.android.data

import com.runtimevulkan.android.model.SceneDocument
import com.runtimevulkan.android.model.SceneObject
import com.runtimevulkan.android.model.SceneVectorKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneCodecTest {
    @Test
    fun readsSharedCppAndroidV2GoldenFixture() {
        val bytes = checkNotNull(javaClass.classLoader?.getResourceAsStream("v2-basic.scene")) {
            "Shared scene fixture v2-basic.scene is missing."
        }.use { it.readBytes() }

        val scene = SceneCodec.decode(bytes)
        val cube = scene.objects.single()
        assertEquals("Golden Cube", cube.name)
        assertEquals(1.5f, cube.x, 0f)
        assertEquals(-2f, cube.y, 0f)
        assertEquals(0.5f, cube.rotationY, 0f)
        assertEquals(2f, cube.scaleX, 0f)
        assertEquals(1f, cube.cameraFov, 0f)
        assertEquals(1.5f, cube.cameraAspect, 0f)
        assertEquals(0, cube.primitive)
        assertEquals(Triple(2f, 3f, 4f), cube.boxCollider)
        assertEquals(2f, cube.rigidbodyMass)
        assertTrue(cube.id.isNotBlank())

        val reopened = SceneCodec.decode(SceneCodec.encode(scene))
        assertEquals(cube.name, reopened.objects.single().name)
        assertEquals(cube.boxCollider, reopened.objects.single().boxCollider)
        assertEquals(cube.rigidbodyMass, reopened.objects.single().rigidbodyMass)
        assertEquals(cube.id, reopened.objects.single().id)
    }

    @Test
    fun readsAndWritesSharedV3FixtureWithStableObjectIdentity() {
        val bytes = checkNotNull(javaClass.classLoader?.getResourceAsStream("v3-stable-ids.scene")) {
            "Shared scene fixture v3-stable-ids.scene is missing."
        }.use { it.readBytes() }
        val source = SceneCodec.decode(bytes)
        val sourceObject = source.objects.single()
        assertEquals("123e4567-e89b-42d3-a456-426614174000", sourceObject.id)

        val reopened = SceneCodec.decode(SceneCodec.encode(source)).objects.single()
        assertEquals(sourceObject.id, reopened.id)
        assertEquals(sourceObject.name, reopened.name)
        assertEquals(sourceObject.x, reopened.x, 0f)
        assertEquals(0.75f, reopened.sphereColliderRadius!!, 0f)
        assertTrue(!reopened.sphereColliderEnabled && reopened.sphereColliderTrigger)
        val animator = checkNotNull(reopened.animator)
        assertEquals(0.25f, animator.timeSeconds, 0f)
        assertEquals(listOf(SceneVectorKey(0f, 1f, 2f, 3f)), animator.position)
        assertEquals(listOf(SceneVectorKey(0.5f, 0.1f, 0.2f, 0.3f)), animator.rotation)
        val audio = checkNotNull(reopened.audioEmitter)
        assertEquals(0.4f, audio.gain, 0f)
        assertTrue(audio.playOnCreate)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDuplicatePersistentIdsInV3() {
        val id = "123e4567-e89b-42d3-a456-426614174000"
        SceneCodec.decode("""
            RUNTIME_SCENE 3
            OBJECT "First" "$id" 0
            OBJECT "Second" "$id" 0
        """.trimIndent().toByteArray())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMalformedPersistentIdsInV3() {
        SceneCodec.decode("RUNTIME_SCENE 3\nOBJECT \"Broken\" \"not-a-uuid\" 0\n".toByteArray())
    }

    @Test
    fun v2MigrationAssignsAnIdThatSurvivesV3SaveAndReload() {
        val migrated = SceneCodec.decode("RUNTIME_SCENE 2\nOBJECT \"Legacy\" 0\n".toByteArray())
        val assignedId = migrated.objects.single().id
        assertTrue(assignedId.isNotBlank())

        val reopened = SceneCodec.decode(SceneCodec.encode(migrated)).objects.single()
        assertEquals(assignedId, reopened.id)
    }

    @Test
    fun versionThreeRoundTripsEditorComponentsAndUnknownRecords() {
        val source = SceneDocument(
            listOf(
                SceneObject(
                    name = "Cube \"A\"",
                    x = 1.25f,
                    y = -2f,
                    z = 3.5f,
                    rotationY = 0.4f,
                    scaleX = 2f,
                    primitive = 0,
                    boxCollider = Triple(2f, 3f, 4f),
                    boxColliderTrigger = true,
                    rigidbodyMass = 1.5f,
                    extras = listOf("CUSTOM_COMPONENT preserved data"),
                ),
            ),
        )

        val restored = SceneCodec.decode(SceneCodec.encode(source))
        assertEquals(source.objects.size, restored.objects.size)
        val item = restored.objects.single()
        assertEquals("Cube \"A\"", item.name)
        assertEquals(1.25f, item.x, 0f)
        assertEquals(-2f, item.y, 0f)
        assertEquals(0.4f, item.rotationY, 0f)
        assertEquals(2f, item.scaleX, 0f)
        assertEquals(Triple(2f, 3f, 4f), item.boxCollider)
        assertTrue(item.boxColliderTrigger)
        assertEquals(1.5f, item.rigidbodyMass)
        assertEquals(listOf("CUSTOM_COMPONENT preserved data"), item.extras)
    }

    @Test
    fun readsLegacyVersionOneScene() {
        val legacy = "RUNTIME_SCENE 1\nOBJECT \"Legacy\" 1 1 2 3 0 0 0 1 1 1 0\n".toByteArray()
        val item = SceneCodec.decode(legacy).objects.single()
        assertEquals("Legacy", item.name)
        assertEquals(1f, item.x, 0f)
        assertEquals(3f, item.z, 0f)
        assertEquals(null, item.primitive)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMultilineObjectNames() {
        SceneCodec.encode(SceneDocument(listOf(SceneObject(name = "One\nTwo"))))
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsUnsupportedVersions() {
        SceneCodec.decode("RUNTIME_SCENE 99\n".toByteArray())
    }
}
