package com.voxnib.studio.ai

import com.voxnib.studio.engine.ObjExport
import com.voxnib.studio.engine.VoxelCommandTarget
import com.voxnib.studio.engine.VoxelEdit
import com.voxnib.studio.engine.VoxelFrameInfo
import com.voxnib.studio.engine.VoxelLayerInfo
import com.voxnib.studio.engine.VoxelMaterial
import com.voxnib.studio.engine.VoxelMaterialType
import com.voxnib.studio.engine.VoxelModelInfo
import com.voxnib.studio.engine.VoxelRaycastHit
import com.voxnib.studio.engine.VoxelSelection
import com.voxnib.studio.mcp.McpProtocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class McpToolAgentTest {

    private class FakeVoxelTarget : VoxelCommandTarget {
        var boxCalls = 0
        private val sx = 16
        private val sy = 16
        private val sz = 16
        private val grid = ByteArray(sx * sy * sz)

        override fun getModelInfo(): VoxelModelInfo = VoxelModelInfo(
            sizeX = sx, sizeY = sy, sizeZ = sz,
            layerCount = 1, activeLayerIndex = 0,
            frameCount = 1, activeFrameIndex = 0,
            canUndo = true, canRedo = false,
            nonEmptyVoxels = grid.count { it.toInt() != 0 },
            layers = listOf(VoxelLayerInfo(1, "Layer 1", visible = true, locked = false)),
            frames = listOf(VoxelFrameInfo(0, 150))
        )
        override fun getRevision(): Long = 1L
        override fun newModel(sx: Int, sy: Int, sz: Int) {}
        override fun resizeModel(sx: Int, sy: Int, sz: Int): Boolean = true
        override fun getVoxel(x: Int, y: Int, z: Int): Int = 0
        override fun getCompositedVolume(): ByteArray = grid.copyOf()
        override fun setVoxel(x: Int, y: Int, z: Int, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int = 1
        override fun setVoxelsBatch(edits: List<VoxelEdit>, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int = edits.size
        override fun fillBox(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int {
            boxCalls++
            val count = (x1 - x0 + 1).coerceAtLeast(0) * (y1 - y0 + 1).coerceAtLeast(0) * (z1 - z0 + 1).coerceAtLeast(0)
            return count
        }
        override fun fillSphere(cx: Float, cy: Float, cz: Float, radius: Float, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int = 1
        override fun fillCylinder(cx: Float, cy: Float, cz: Float, radius: Float, height: Int, axis: Int, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int = 1
        override fun floodFill3D(x: Int, y: Int, z: Int, colorIndex: Int): Int = 1
        override fun extrudeFace(x: Int, y: Int, z: Int, nx: Int, ny: Int, nz: Int, colorIndex: Int): Int = 1
        override fun hollowModel(): Int = 0
        override fun mirrorModel(axis: Int): Int = 0
        override fun clearActiveLayer(): Int = 0
        override fun raycast(ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float) =
            VoxelRaycastHit(false, false, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0)
        override fun getGreedyMesh(): FloatArray = FloatArray(0)
        override fun getPalette(): IntArray = IntArray(256) { if (it == 0) 0 else 0xFFFF6B4A.toInt() }
        override fun setPaletteColor(index: Int, argb: Int) {}
        override fun setPalette(colors: IntArray) {}
        override fun getMaterials(): List<VoxelMaterial> = List(256) { VoxelMaterial() }
        override fun setMaterial(index: Int, type: VoxelMaterialType, emission: Float, metallic: Float, roughness: Float) {}
        override fun addLayer(name: String): Int = 1
        override fun deleteLayer(index: Int): Boolean = true
        override fun renameLayer(index: Int, name: String): Boolean = true
        override fun setLayerVisible(index: Int, visible: Boolean): Boolean = true
        override fun setLayerLocked(index: Int, locked: Boolean): Boolean = true
        override fun setActiveLayer(index: Int): Boolean = true
        override fun addFrame(duplicateActive: Boolean, durationMs: Int): Int = 1
        override fun deleteFrame(index: Int): Boolean = true
        override fun setActiveFrame(index: Int): Boolean = true
        override fun setFrameDuration(index: Int, durationMs: Int): Boolean = true
        override fun beginTransaction() {}
        override fun endTransaction() {}
        override fun undo(): Boolean = true
        override fun redo(): Boolean = true
        override fun writeVoxBytes(): ByteArray = byteArrayOf()
        override fun readVoxBytes(bytes: ByteArray): Boolean = true
        override fun exportObj(mtlFileName: String) = ObjExport("", "")
        override fun getSelection(): VoxelSelection = VoxelSelection()
        override fun setSelection(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int) {}
        override fun clearSelection() {}
        override fun moveSelection(dx: Int, dy: Int, dz: Int): Int = 0
        override fun rotateSelectionY90(): Int = 0
        override fun flipSelection(axis: Int): Int = 0
        override fun cropToSelection(): Boolean = true
        override fun extractBoxVoxels(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int): ByteArray = ByteArray(1)
        override fun placeStamp(sx: Int, sy: Int, sz: Int, voxels: ByteArray, ox: Int, oy: Int, oz: Int): Int = 1
        override fun renderPathTraced(
            width: Int, height: Int, samples: Int, bounces: Int,
            camX: Float, camY: Float, camZ: Float,
            targetX: Float, targetY: Float, targetZ: Float, timeOfDay: Int,
            transparentBg: Boolean, exposure: Float, bloomStrength: Float
        ): IntArray = IntArray(width * height)
    }

    private val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 9, 9, 4)

    private fun protocol(target: FakeVoxelTarget): McpProtocol = McpProtocol(
        engine = target,
        pngEncoder = { _, _, _ -> fakePng }
    )

    private class ScriptedClient(
        private val responses: List<ChatResponse>,
        private val onCall: (suspend (Int) -> Unit)? = null
    ) : OpenAiChatClient {
        val requests = ArrayList<ChatRequest>()
        override suspend fun chatCompletion(request: ChatRequest): ChatResponse {
            requests.add(request)
            val index = requests.size - 1
            onCall?.invoke(index)
            return responses.getOrElse(index) { responses.last() }
        }
    }

    private fun toolCall(id: String, name: String, args: String) =
        OpenAiToolCall(id = id, name = name, argumentsJson = args)

    private fun settings(maxSteps: Int = 12, vision: Boolean = true, compact: Boolean = true, proMode: Boolean = false) = AiSettings(
        presetId = "openai",
        baseUrl = "https://api.openai.com/v1",
        model = "mock-model",
        apiKey = "test-key",
        maxToolSteps = maxSteps,
        visionEnabled = vision,
        compactToolSet = compact,
        proMode = proMode
    )

    @Test
    fun multiTurnLoopBuildsBoxVerifiesWithRenderViewAndFinishes() = runBlocking {
        val target = FakeVoxelTarget()
        val proto = protocol(target)
        val client = ScriptedClient(
            listOf(
                ChatResponse(
                    content = null,
                    toolCalls = listOf(
                        toolCall(
                            "call_box",
                            "fill_box",
                            """{"x0":0,"y0":0,"z0":0,"x1":1,"y1":1,"z1":1,"color":1}"""
                        )
                    ),
                    finishReason = "tool_calls",
                    usage = TokenUsage(10, 5, 15)
                ),
                ChatResponse(
                    content = null,
                    toolCalls = listOf(toolCall("call_png", "render_view", """{"yaw":45,"pitch":28}""")),
                    finishReason = "tool_calls",
                    usage = TokenUsage(20, 5, 25)
                ),
                ChatResponse(
                    content = "Built your 2x2x2 voxel cube!",
                    toolCalls = emptyList(),
                    finishReason = "stop",
                    usage = TokenUsage(30, 10, 40)
                )
            )
        )
        val events = ArrayList<AgentEvent>()
        val agent = McpToolAgent(client, proto, settings())
        val result = agent.run(
            history = emptyList(),
            userPrompt = "Build a 2x2x2 cube",
            onEvent = { events.add(it) }
        )

        assertEquals("Built your 2x2x2 voxel cube!", result.finalText)
        assertEquals(3, result.steps)
        assertFalse(result.stoppedByCircuitBreaker)
        assertFalse(result.stoppedByStepLimit)
        assertEquals(1, target.boxCalls)

        assertEquals(2, result.toolCalls.size)
        assertEquals("fill_box", result.toolCalls[0].name)
        assertEquals(ToolCallStatus.OK, result.toolCalls[0].status)
        assertEquals("render_view", result.toolCalls[1].name)
        assertEquals(ToolCallStatus.OK, result.toolCalls[1].status)
        assertNotNull(result.toolCalls[1].pngBytes)
        assertTrue(fakePng.contentEquals(result.toolCalls[1].pngBytes))
        assertNull(result.toolCalls[0].pngBytes)

        assertEquals(60, result.usage.promptTokens)
        assertEquals(20, result.usage.completionTokens)
        assertEquals(80, result.usage.totalTokens)
        val lastUsageEvent = events.filterIsInstance<AgentEvent.Usage>().last()
        assertEquals(80, lastUsageEvent.total.totalTokens)
        assertTrue(events.filterIsInstance<AgentEvent.AssistantText>().last().isFinal)

        val firstRequest = client.requests[0]
        assertEquals("mock-model", firstRequest.model)
        assertEquals("system", firstRequest.messages[0].role)
        assertTrue(firstRequest.messages[0].content!!.contains("16×16×16"))
        assertTrue(firstRequest.messages[0].content!!.contains("fill_box"))
        assertTrue(firstRequest.messages[0].content!!.contains("render_view"))
        assertTrue(firstRequest.tools.isNotEmpty())
        assertTrue(firstRequest.tools.none { it.name == "export_turntable_gif" })

        val thirdRequest = client.requests[2]
        val imageMsg = thirdRequest.messages.last { it.role == "user" }
        assertEquals(Base64.getEncoder().encodeToString(fakePng), imageMsg.imageBase64Png)
        assertEquals("call_png", thirdRequest.messages.last { it.role == "tool" }.toolCallId)
    }

    @Test
    fun visionDisabledDoesNotAttachImageMessages() = runBlocking {
        val target = FakeVoxelTarget()
        val proto = protocol(target)
        val client = ScriptedClient(
            listOf(
                ChatResponse(
                    content = null,
                    toolCalls = listOf(toolCall("call_png", "render_view", "{}")),
                    finishReason = "tool_calls",
                    usage = TokenUsage(1, 1, 2)
                ),
                ChatResponse("Done", emptyList(), "stop", TokenUsage(1, 1, 2))
            )
        )
        val agent = McpToolAgent(client, proto, settings(vision = false))
        val result = agent.run(history = emptyList(), userPrompt = "render")
        assertEquals("Done", result.finalText)
        assertNotNull(result.toolCalls.single().pngBytes)
        val secondMessages = client.requests[1].messages
        assertTrue(secondMessages.none { it.imageBase64Png != null })
    }

    @Test
    fun stepLimitStopsRunawayToolCalls() = runBlocking {
        val target = FakeVoxelTarget()
        val proto = protocol(target)
        val alwaysCall = ChatResponse(
            content = null,
            toolCalls = listOf(toolCall("call_box", "fill_box", """{"x0":0,"y0":0,"z0":0,"x1":0,"y1":0,"z1":0,"color":1}""")),
            finishReason = "tool_calls",
            usage = TokenUsage(2, 2, 4)
        )
        val client = ScriptedClient(listOf(alwaysCall))
        val agent = McpToolAgent(client, proto, settings(maxSteps = 2))
        val result = agent.run(history = emptyList(), userPrompt = "loop forever")

        assertTrue(result.stoppedByStepLimit)
        assertFalse(result.stoppedByCircuitBreaker)
        assertEquals(2, result.steps)
        assertEquals(2, client.requests.size)
        assertTrue(result.finalText.contains("max tool steps"))
    }

    @Test
    fun circuitBreakerStopsAfterThreeIdenticalFailures() = runBlocking {
        val target = FakeVoxelTarget()
        val proto = protocol(target)
        val failingCall = ChatResponse(
            content = null,
            toolCalls = listOf(toolCall("call_bad", "fill_box", """{"color":1}""")),
            finishReason = "tool_calls",
            usage = TokenUsage(1, 1, 2)
        )
        val client = ScriptedClient(listOf(failingCall))
        val agent = McpToolAgent(client, proto, settings(maxSteps = 10))
        val result = agent.run(history = emptyList(), userPrompt = "break the loop")

        assertTrue(result.stoppedByCircuitBreaker)
        assertFalse(result.stoppedByStepLimit)
        assertEquals(3, result.steps)
        assertEquals(3, client.requests.size)
        assertEquals(3, result.toolCalls.size)
        assertTrue(result.toolCalls.all { it.status == ToolCallStatus.ERROR })
        assertTrue(result.finalText.contains("Stopped after 3 identical failed tool calls"))
    }

    @Test
    fun cancellingTheRunStopsCooperatively() = runBlocking {
        val target = FakeVoxelTarget()
        val proto = protocol(target)
        val secondCallStarted = CompletableDeferred<Unit>()
        val client = ScriptedClient(
            responses = listOf(
                ChatResponse(
                    content = null,
                    toolCalls = listOf(toolCall("call_box", "fill_box", """{"x0":0,"y0":0,"z0":0,"x1":0,"y1":0,"z1":0,"color":1}""")),
                    finishReason = "tool_calls",
                    usage = TokenUsage(1, 1, 2)
                )
            ),
            onCall = { index ->
                if (index >= 1) {
                    secondCallStarted.complete(Unit)
                    delay(60_000)
                }
            }
        )
        val agent = McpToolAgent(client, proto, settings())
        var completedNormally = false
        val job = launch {
            agent.run(history = emptyList(), userPrompt = "cancel me")
            completedNormally = true
        }
        secondCallStarted.await()
        job.cancel()
        job.join()

        assertTrue(job.isCancelled)
        assertFalse(completedNormally)
        assertFalse(job.isActive)
        assertEquals(1, target.boxCalls)
    }

    @Test
    fun modelContextSummaryReflectsLiveVolume() {
        val summary = McpToolAgent.buildModelContextSummary(protocol(FakeVoxelTarget()))
        assertTrue(summary.contains("16×16×16"))
        assertTrue(summary.contains("Layer 1"))
        assertTrue(summary.contains("#FF6B4A"))
    }

    @Test
    fun proModeUsesFullToolsetEnforcesMinStepsAndInjectsGuide() = runBlocking {
        val target = FakeVoxelTarget()
        val proto = protocol(target)
        val client = ScriptedClient(
            listOf(ChatResponse("Ready!", emptyList(), "stop", TokenUsage(1, 1, 2)))
        )
        val agent = McpToolAgent(client, proto, settings(maxSteps = 4, compact = true, proMode = true))
        val result = agent.run(history = emptyList(), userPrompt = "Build hero")
        assertEquals("Ready!", result.finalText)
        val req = client.requests.single()
        assertEquals(proto.toolCount, req.tools.size)
        assertTrue(req.messages[0].content!!.contains("Pro Mode workflow"))
        assertTrue(req.messages[0].content!!.contains("render_procedural_animation"))
    }

    @Test
    fun proModeRetriesTransientNetworkDropAndEmitsStreamReset() = runBlocking {
        val target = FakeVoxelTarget()
        val proto = protocol(target)
        var attempts = 0
        val flakyClient = object : OpenAiChatClient {
            override suspend fun chatCompletion(request: ChatRequest): ChatResponse {
                attempts++
                if (attempts == 1) throw java.io.IOException("Software caused connection abort")
                return ChatResponse("Recovered!", emptyList(), "stop", TokenUsage(2, 3, 5))
            }
        }
        val events = ArrayList<AgentEvent>()
        val agent = McpToolAgent(
            flakyClient,
            proto,
            settings(proMode = true),
            retryDelaysMs = listOf(1L, 1L)
        )
        val result = agent.run(history = emptyList(), userPrompt = "retry test", onEvent = { events.add(it) })
        assertEquals(2, attempts)
        assertEquals("Recovered!", result.finalText)
        assertTrue(events.any { it is AgentEvent.StreamReset })
    }
}
