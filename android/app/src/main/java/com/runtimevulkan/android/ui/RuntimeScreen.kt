package com.runtimevulkan.android.ui

import android.app.Activity
import android.util.Log
import com.runtimevulkan.android.BuildConfig
import com.runtimevulkan.android.EngineServiceClient
import com.runtimevulkan.android.NativeRendererRecoveryRelay
import com.runtimevulkan.android.NativeSurfaceWorkers
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.runtimevulkan.android.model.ProjectRecord
import com.runtimevulkan.android.model.GameAspectMode
import com.runtimevulkan.android.model.NativeSceneSnapshot
import com.runtimevulkan.android.model.SceneDocument
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun RuntimeScreen(
    project: ProjectRecord,
    scene: SceneDocument,
    aspectMode: GameAspectMode,
    onStop: () -> Unit,
    onSceneStep: (Int) -> Unit,
) {
    val view = LocalView.current
    val engineClient = remember { EngineServiceClient(view.context) }
    DisposableEffect(engineClient) {
        onDispose {
            runCatching { NativeSurfaceWorkers.runtime.execute { engineClient.close() } }
        }
    }
    DisposableEffect(view) {
        val activity = view.context as? Activity
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var menuVisible by rememberSaveable { mutableStateOf(false) }
    var menuAlpha by rememberSaveable { mutableStateOf(1f) }
    var frameCount by rememberSaveable { mutableStateOf(0) }
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var surfaceViewGeneration by remember { mutableStateOf(0) }
    var measuredFps by remember { mutableStateOf("-- FPS") }
    var measuredFrameTime by remember { mutableStateOf("-- ms") }
    var nativeFrameCount by remember { mutableStateOf(0L) }
    var processMemory by remember { mutableStateOf("-- MiB") }
    var runtimeDiagnostics by remember { mutableStateOf("Waiting for Vulkan runtime") }
    val rendererRecovery = remember { NativeRendererRecoveryRelay() }
    val animatedMenuAlpha by animateFloatAsState(menuAlpha, label = "floating menu opacity")

    LaunchedEffect(scene) {
        val snapshot = NativeSceneSnapshot.from(scene)
        runCatching { withContext(Dispatchers.IO) { engineClient.setScene(snapshot.objectData, snapshot.cameraData) } }
            .onFailure { Log.e("RuntimeVulkan", "Scene submission failed", it) }
    }

    LaunchedEffect(Unit) {
        while (true) {
            runCatching {
                withContext(Dispatchers.IO) {
                    Triple(engineClient.frameMetrics(), engineClient.runtimeDiagnostics(), engineClient.processPssKb())
                }
            }.onSuccess { (metrics, diagnostics, pssKilobytes) ->
                if (metrics.size >= 6) {
                    measuredFps = if (metrics[0] > 0f) "${metrics[0].roundToInt()} FPS" else "-- FPS"
                    measuredFrameTime = if (metrics[1] > 0f) String.format(Locale.US, "%.1f ms", metrics[1]) else "-- ms"
                    nativeFrameCount = metrics[2].toLong()
                }
                    processMemory = String.format(Locale.US, "%.1f MiB", pssKilobytes / 1024f)
                runtimeDiagnostics = diagnostics
                runCatching { rendererRecovery.observe(diagnostics) }
                    .onFailure { Log.e("RuntimeVulkan", "Renderer recovery request failed", it) }
            }.onFailure {
                Log.e("RuntimeVulkan", "Runtime diagnostics query failed", it)
            }
            delay(1_000)
        }
    }

    LaunchedEffect(menuVisible) {
        if (menuVisible) {
            menuAlpha = 1f
            delay(3_000)
            menuAlpha = 0.5f
        }
    }

    BackHandler {
        if (controlsVisible) {
            controlsVisible = false
            menuVisible = true
            menuAlpha = 1f
        } else {
            controlsVisible = true
            menuVisible = false
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF12191C))) {
        RuntimeViewportContainer(engineClient, aspectMode, rendererRecovery, surfaceViewGeneration, Modifier.fillMaxSize())

        if (controlsVisible) {
            Surface(
                modifier = Modifier.align(Alignment.Center).width(360.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(14.dp),
                shadowElevation = 12.dp,
                tonalElevation = 3.dp,
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(Modifier.height(38.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (paused) "Paused" else "Running", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(project.name, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                        }
                        IconButton(onClick = { controlsVisible = false; menuVisible = true; menuAlpha = 1f }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Outlined.Close, "关闭控制面板")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 9.dp)) {
                        Button(onClick = { paused = !paused }, modifier = Modifier.weight(1f)) { Text(if (paused) "继续" else "暂停") }
                        FilledTonalButton(
                            onClick = {
                                if (paused) {
                                    frameCount++
                                    onSceneStep(frameCount)
                                }
                            },
                            enabled = paused,
                            modifier = Modifier.weight(1f),
                        ) { Text("单步") }
                    }
                    OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(39.dp)) { Text("停止并返回编辑器") }
                    Row(Modifier.padding(top = 10.dp).clip(RoundedCornerShape(7.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(9.dp)) {
                        RuntimeMetric("帧率", measuredFps, Modifier.weight(1f))
                        RuntimeMetric("帧耗时", measuredFrameTime, Modifier.weight(1f))
                        RuntimeMetric("帧", nativeFrameCount.toString(), Modifier.weight(0.6f))
                    }
                    Row(Modifier.padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf("性能", "日志", "诊断").forEachIndexed { index, label ->
                            Surface(
                                color = if (selectedTab == index) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent,
                                shape = RoundedCornerShape(5.dp),
                                modifier = Modifier.clickable { selectedTab = index }.padding(horizontal = 9.dp, vertical = 5.dp),
                            ) { Text(label, color = if (selectedTab == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                    Text(
                        when (selectedTab) {
                            0 -> "进程 PSS: $processMemory。帧耗时为 acquire/submit/present 端到端观测，不是 GPU 硬件计时。"
                            1 -> "Vulkan 输出到 Android logcat；帧错误和生命周期状态见诊断。"
                            else -> runtimeDiagnostics
                        },
                        Modifier.padding(top = 4.dp, bottom = 2.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    if (BuildConfig.DEBUG && selectedTab == 2) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    if (!engineClient.injectSurfaceLostForTest()) {
                                        Log.w("RuntimeVulkan", "Surface-loss test injection was not accepted")
                                    }
                                },
                                modifier = Modifier.weight(1f).height(36.dp),
                            ) { Text("表面丢失", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) }
                            OutlinedButton(
                                onClick = {
                                    if (!engineClient.injectDeviceLostForTest()) {
                                        Log.w("RuntimeVulkan", "Device-loss test injection was not accepted")
                                    }
                                },
                                modifier = Modifier.weight(1f).height(36.dp),
                            ) { Text("设备丢失", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) }
                            OutlinedButton(
                                onClick = { surfaceViewGeneration++ },
                                modifier = Modifier.weight(1f).height(36.dp),
                            ) { Text("重建视图", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }
            }
        } else if (menuVisible) {
            Surface(
                modifier = Modifier.align(Alignment.TopStart).padding(14.dp).size(38.dp).alpha(animatedMenuAlpha),
                color = Color(0xFF172127),
                shape = CircleShape,
                shadowElevation = 2.dp,
            ) {
                Box(Modifier.clickable { controlsVisible = true; menuVisible = false; selectedTab = 0 }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Menu, "打开运行控制", tint = Color.White, modifier = Modifier.size(19.dp))
                }
            }
        }
    }
}

@Composable
private fun RuntimeViewportContainer(
    engineClient: EngineServiceClient,
    aspectMode: GameAspectMode,
    rendererRecovery: NativeRendererRecoveryRelay,
    surfaceViewGeneration: Int,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        val surfaceModifier = if (aspectMode == GameAspectMode.DEVICE_FILL) {
            Modifier.fillMaxSize()
        } else {
            val targetAspect = 16f / 9f
            val availableAspect = maxWidth.value / maxHeight.value
            val viewportWidth = if (availableAspect > targetAspect) maxHeight * targetAspect else maxWidth
            val viewportHeight = if (availableAspect > targetAspect) maxHeight else maxWidth / targetAspect
            Modifier.width(viewportWidth).height(viewportHeight)
        }
        key(surfaceViewGeneration) {
            NativeVulkanSurface(engineClient, surfaceModifier, rendererRecovery)
        }
    }
}

@Composable
private fun RuntimeMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}
