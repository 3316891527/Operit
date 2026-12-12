package com.ai.assistance.operit.ui.features.support.demo.screens

import android.Manifest
import android.widget.Toast
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.support.demo.permissions.grantWorkspaceTree
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.ui.features.support.demo.components.PermissionAbilitiesPanel
import com.ai.assistance.operit.ui.features.support.demo.components.PermissionBasicsPanel
import com.ai.assistance.operit.ui.features.support.demo.components.PermissionDetailSheet
import com.ai.assistance.operit.ui.features.support.demo.components.PermissionModeCard
import com.ai.assistance.operit.ui.features.support.demo.components.PermissionServicesSection
import com.ai.assistance.operit.ui.features.support.demo.presentation.PermissionSheet
import com.ai.assistance.operit.ui.features.support.demo.viewmodel.PermissionGrantViewModel

@Composable
internal fun PermissionGrantScreen(
    onOpenTerminalSetup: () -> Unit,
    hasBackgroundImage: Boolean,
    model: PermissionGrantViewModel = viewModel(),
) {
    val state by model.state.collectAsStateWithLifecycle()
    val mode by model.currentMode.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var sheet by remember { mutableStateOf<PermissionSheet?>(null) }
    var standardExpanded by rememberSaveable { mutableStateOf(false) }
    var basicExpanded by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val treeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch {
            try {
                grantWorkspaceTree(context, uri)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                Toast.makeText(context, R.string.permission_tree_failed, Toast.LENGTH_LONG).show()
            } finally {
                model.refresh()
            }
        }
    }
    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { model.refresh() }

    DisposableEffect(lifecycle, model) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) model.refresh(clearVersionCache = true)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    PermissionGrantTheme {
        val currentMode = mode
        val pageBackground = if (hasBackgroundImage) Color.Transparent else MaterialTheme.colorScheme.background
        Box(
            modifier = Modifier.fillMaxSize().background(pageBackground).verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter,
        ) {
            BoxWithConstraints(
                modifier = Modifier.widthIn(max = 900.dp).fillMaxWidth()
                    .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
            ) {
                val modeAndServices: @Composable () -> Unit = {
                    PermissionModeCard(
                        mode = currentMode,
                        state = state,
                        onRefresh = { model.refresh(clearVersionCache = true) },
                        onSwitchMode = { sheet = PermissionSheet.Mode },
                    )
                    if (currentMode != null) {
                        PermissionServicesSection(currentMode, state) { sheet = PermissionSheet.Service(it) }
                    }
                }
                val abilitiesAndBasics: @Composable () -> Unit = {
                    if (currentMode != null) {
                        PermissionAbilitiesPanel(
                            capabilities = state.capabilities(currentMode),
                            state = state,
                            expanded = standardExpanded,
                            onToggle = { standardExpanded = !standardExpanded },
                            onAbility = { sheet = PermissionSheet.Ability(it) },
                        )
                        PermissionBasicsPanel(
                            state = state,
                            expanded = basicExpanded,
                            onToggle = { basicExpanded = !basicExpanded },
                            onPermission = { sheet = PermissionSheet.Basic(it) },
                        )
                    }
                }
                if (maxWidth >= 700.dp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            modeAndServices()
                        }
                        Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            abilitiesAndBasics()
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        modeAndServices()
                        abilitiesAndBasics()
                    }
                }
            }
        }

        val visibleSheet = sheet
        if (visibleSheet != null && currentMode != null) {
            PermissionDetailSheet(
                sheet = visibleSheet,
                currentMode = currentMode,
                state = state,
                onOpen = { sheet = it },
                onDismiss = { sheet = null },
                onApply = { selected ->
                    model.applyMode(selected) {
                        if (sheet == PermissionSheet.Mode) sheet = null
                    }
                },
                onRequestShizuku = model::requestShizuku,
                onRequestRoot = model::requestRoot,
                onRequestDirectory = {
                    try {
                        treeLauncher.launch(null)
                    } catch (_: RuntimeException) {
                        Toast.makeText(context, R.string.permission_tree_failed, Toast.LENGTH_LONG).show()
                    }
                },
                onRequestLocation = {
                    locationLauncher.launch(
                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    )
                },
                onOpenTerminalSetup = {
                    sheet = null
                    onOpenTerminalSetup()
                },
            )
        }
    }
}

@Composable
private fun PermissionGrantTheme(content: @Composable () -> Unit) {
    val appColors = MaterialTheme.colorScheme
    // 浅色页面沿用设计稿的暖白和钴蓝，深色页面使用应用当前配色。
    val colors = if (appColors.surface.luminance() < 0.5f) appColors else appColors.copy(
        primary = Color(0xFF2C48CC),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFEBEFFE),
        onPrimaryContainer = Color(0xFF213BB4),
        background = Color(0xFFF7F6F0),
        onBackground = Color(0xFF202536),
        surface = Color(0xFFFFFEFA),
        onSurface = Color(0xFF202536),
        surfaceTint = Color(0xFF2C48CC),
        onSurfaceVariant = Color(0xFF5C6271),
        surfaceContainerLow = Color(0xFFFAF9F4),
        surfaceContainer = Color(0xFFF3F2EB),
        surfaceContainerHigh = Color(0xFFEFEEE9),
        surfaceContainerHighest = Color(0xFFEBEAE4),
        outline = Color(0xFF767C88),
        outlineVariant = Color(0xFFE3E2DB),
    )
    MaterialTheme(colorScheme = colors, content = content)
}
