package com.example.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.darken.ExtraDimDetector
import com.example.data.model.BatterySaverConfig
import com.example.data.model.CalibrationConfig
import com.example.data.model.DarkenConfig
import com.example.data.model.OffsetEasingStyle
import com.example.data.model.OriginalMedia
import com.example.data.model.PageItem
import com.example.data.model.PageTransitionSetting
import com.example.data.model.WallpaperAppState
import com.example.data.repository.WallpaperRepository
import com.example.diagnostics.WallpaperDiagnosticsRecorder
import com.example.power.BatterySaverMonitor
import com.example.power.PowerSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream

class WallpaperViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = WallpaperRepository.getInstance(application)

    val appState: StateFlow<WallpaperAppState> = repository.appState
    val originals: StateFlow<List<OriginalMedia>> = repository.originals

    fun loadPagePreviewBitmap(
        pageIndex: Int,
        width: Int,
        height: Int,
        darkened: Boolean = false
    ): Bitmap? =
        try {
            repository.getCroppedBitmap(pageIndex, width, height, darkened = darkened)
                ?.takeUnless { it.isRecycled }
                ?.copy(Bitmap.Config.ARGB_8888, false)
        } catch (e: OutOfMemoryError) {
            Log.e("WallpaperViewModel", "Failed to create preview for page $pageIndex", e)
            null
        }

    private val _isWallpaperActive = MutableStateFlow(false)
    val isWallpaperActive: StateFlow<Boolean> = _isWallpaperActive.asStateFlow()

    private val _isSystemDarkMode = MutableStateFlow(false)
    val isSystemDarkMode: StateFlow<Boolean> = _isSystemDarkMode.asStateFlow()

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _powerSnapshot = MutableStateFlow(PowerSnapshot())
    val powerSnapshot: StateFlow<PowerSnapshot> = _powerSnapshot.asStateFlow()

    private val batterySaverMonitor = BatterySaverMonitor(application) { snapshot ->
        _powerSnapshot.value = snapshot
    }

    init {
        checkStatus()
        batterySaverMonitor.start()
    }

    override fun onCleared() {
        batterySaverMonitor.stop()
        super.onCleared()
    }

    fun checkStatus() {
        // The wallpaper is rendered by the Launcher surface, not installed as a system wallpaper.
        _isWallpaperActive.value = true
        _isSystemDarkMode.value = ExtraDimDetector.isSystemDarkThemeActive(getApplication())
    }

    fun refreshSystemDarkMode(isDark: Boolean) {
        _isSystemDarkMode.value = isDark
    }

    fun importMedia(uri: Uri, onComplete: (OriginalMedia?) -> Unit = {}) {
        viewModelScope.launch {
            _isImporting.value = true
            try {
                val media = repository.importFromUri(uri)
                onComplete(media)
            } catch (e: Exception) {
                onComplete(null)
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun deleteOriginal(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteOriginal(id)
        }
    }

    fun duplicateOriginal(id: String, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            try {
                onDone(repository.duplicateOriginal(id) != null)
            } catch (e: Exception) {
                Log.e("WallpaperViewModel", "Failed to duplicate media $id", e)
                onDone(false)
            }
        }
    }

    fun assignOriginalToPage(
        originalId: String,
        pageIndex: Int,
        targetWidth: Int,
        targetHeight: Int,
        onDone: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            try {
                onDone(
                    repository.assignOriginalToPage(
                        originalId = originalId,
                        pageIndex = pageIndex,
                        targetWidth = targetWidth,
                        targetHeight = targetHeight
                    )
                )
            } catch (e: Exception) {
                Log.e("WallpaperViewModel", "Failed to assign media $originalId", e)
                onDone(false)
            }
        }
    }

    fun setPageCount(count: Int) {
        val validCount = count.coerceIn(2, 7)
        val currentCalib = appState.value.calibration
        val currentPages = appState.value.pages.toMutableList()

        // Generate offsets
        val uniformOffsets = (0 until validCount).map { i ->
            if (validCount <= 1) 0f else i.toFloat() / (validCount - 1).toFloat()
        }

        // Adjust pages list
        while (currentPages.size < validCount) {
            val idx = currentPages.size
            currentPages.add(
                PageItem(
                    pageIndex = idx,
                    customLabel = "Page ${idx + 1}",
                    isBlank = true
                )
            )
        }
        val trimmedPages = currentPages.take(validCount).mapIndexed { idx, item ->
            item.copy(
                pageIndex = idx,
                customLabel = if (idx == currentCalib.homePageIndex.coerceIn(0, validCount - 1)) "Home" else "Page ${idx + 1}"
            )
        }

        val newCalib = currentCalib.copy(
            pageCount = validCount,
            homePageIndex = currentCalib.homePageIndex.coerceIn(0, validCount - 1),
            customOffsets = uniformOffsets
        )

        val transitions = appState.value.transitions.take((validCount - 1).coerceAtLeast(0)).toMutableList()
        while (transitions.size < validCount - 1) {
            transitions.add(transitions.lastOrNull() ?: PageTransitionSetting())
        }
        repository.updateState {
            it.copy(
                calibration = newCalib,
                pages = trimmedPages,
                transitions = transitions,
                transitionType = transitions.firstOrNull()?.universalTransitionId ?: it.transitionType
            )
        }
    }

    fun setHomePage(index: Int) {
        val currentCalib = appState.value.calibration
        val validIndex = index.coerceIn(0, currentCalib.pageCount - 1)
        val newCalib = currentCalib.copy(homePageIndex = validIndex)

        val updatedPages = appState.value.pages.map {
            it.copy(customLabel = if (it.pageIndex == validIndex) "Home" else "Page ${it.pageIndex + 1}")
        }

        // Immediately update saved offset to the newly designated home page
        repository.saveLastKnownOffset(newCalib.getHomeOffset())

        repository.updateState {
            it.copy(calibration = newCalib, pages = updatedPages)
        }
    }

    fun updateCustomOffsets(newOffsets: List<Float>) {
        val currentCalib = appState.value.calibration
        val newCalib = currentCalib.copy(customOffsets = newOffsets)
        repository.updateState { it.copy(calibration = newCalib) }
    }

    fun resetOffsetsToUniform() {
        val count = appState.value.calibration.pageCount
        val uniformOffsets = (0 until count).map { i ->
            if (count <= 1) 0f else i.toFloat() / (count - 1).toFloat()
        }
        updateCustomOffsets(uniformOffsets)
    }

    fun setTransition(transitionId: String) {
        repository.setTransitionForAllBoundaries(transitionId)
    }

    fun updatePageTransition(boundaryIndex: Int, setting: PageTransitionSetting) {
        repository.updatePageTransition(boundaryIndex, setting)
    }

    fun selectPreset(presetId: String) {
        repository.selectPreset(presetId, appState.value.calibration.pageCount)
    }

    fun createDefaultPreset(name: String): String? {
        val calib = appState.value.calibration
        return repository.createDefaultPreset(name, calib.pageCount, calib.homePageIndex)
    }

    fun duplicatePreset(presetId: String, name: String): String? =
        repository.duplicatePreset(presetId, name, appState.value.calibration.pageCount)

    fun deletePreset(presetId: String): Boolean =
        repository.deletePreset(presetId, appState.value.calibration.pageCount)

    fun renamePreset(presetId: String, name: String): Boolean =
        repository.renamePreset(presetId, name)

    fun updatePageSettings(
        pageIndex: Int,
        page: PageItem,
        targetWidth: Int,
        targetHeight: Int,
        onDone: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            try {
                onDone(repository.updatePageSettings(pageIndex, page, targetWidth, targetHeight))
            } catch (e: Exception) {
                Log.e("WallpaperViewModel", "Failed to update page $pageIndex", e)
                onDone(false)
            }
        }
    }

    fun toggleResumeFade(enabled: Boolean) {
        repository.updateState { it.copy(resumeFadeEnabled = enabled) }
    }

    fun toggleEntryZoom(enabled: Boolean) {
        repository.updateState { it.copy(entryZoomEnabled = enabled) }
    }

    fun setEntryZoomStartScale(scale: Float) {
        repository.updateState {
            it.copy(
                entryZoomStartScale = scale.coerceIn(
                    WallpaperAppState.MIN_ENTRY_ZOOM_START_SCALE,
                    WallpaperAppState.MAX_ENTRY_ZOOM_START_SCALE
                )
            )
        }
    }

    fun toggleEntryBlackFade(enabled: Boolean) {
        repository.updateState { it.copy(entryBlackFadeEnabled = enabled) }
    }

    fun setEntryBlackFadeMaxAlpha(alpha: Float) {
        repository.updateState {
            it.copy(entryBlackFadeMaxAlpha = alpha.coerceIn(0.1f, 1f))
        }
    }

    fun toggleEntryBlur(enabled: Boolean) {
        repository.updateState { it.copy(entryBlurEnabled = enabled) }
    }

    fun setEntryBlurStrength(strength: Float) {
        repository.updateState {
            it.copy(entryBlurStrength = strength.coerceIn(0.1f, 1f))
        }
    }

    fun setEntryDurationMs(durationMs: Int) {
        repository.updateState {
            it.copy(
                entryDurationMs = durationMs.coerceIn(
                    WallpaperAppState.MIN_ENTRY_DURATION_MS,
                    WallpaperAppState.MAX_ENTRY_DURATION_MS
                )
            )
        }
    }

    fun toggleOffsetDebugOverlay(enabled: Boolean) {
        repository.updateState { it.copy(showOffsetDebugOverlay = enabled) }
    }

    fun toggleFrameDebugIndicator(enabled: Boolean) {
        repository.updateState { it.copy(showFrameDebugIndicator = enabled) }
    }

    fun toggleSignalDebugOverlay(enabled: Boolean) {
        repository.updateState { it.copy(showSignalDebugOverlay = enabled) }
    }

    fun toggleMotionBlur(enabled: Boolean) {
        repository.updateState { it.copy(motionBlurEnabled = enabled) }
    }

    fun setMotionBlurStrengthPercent(percent: Int) {
        repository.updateState {
            it.copy(
                motionBlurStrengthPercent = percent.coerceIn(
                    0,
                    WallpaperAppState.MAX_MOTION_BLUR_STRENGTH_PERCENT
                )
            )
        }
    }

    fun toggleOffsetEasing(enabled: Boolean) {
        repository.updateState { it.copy(offsetEasingEnabled = enabled) }
    }

    fun setOffsetEasingStyle(style: OffsetEasingStyle) {
        repository.updateState { it.copy(offsetEasingStyle = style) }
    }

    fun setOffsetEasingLinearZonePercent(percent: Int) {
        repository.updateState {
            it.copy(offsetEasingLinearZonePercent = percent.coerceIn(0, 100))
        }
    }

    fun setOffsetEasingStrength(strength: Int) {
        repository.updateState {
            it.copy(offsetEasingStrength = strength.coerceIn(0, 100))
        }
    }

    fun setAnimationFrameRate(frameRate: Int) {
        require(frameRate in WallpaperAppState.supportedAnimationFrameRates) {
            "Unsupported animation frame rate: $frameRate"
        }
        repository.updateState { it.copy(animationFrameRate = frameRate) }
    }

    fun updateBatterySaverConfig(config: BatterySaverConfig) {
        val normalized = config.normalized()
        repository.updateState { it.copy(batterySaver = normalized) }
    }

    fun updateDarkenConfig(darkenConfig: DarkenConfig) {
        val normalized = darkenConfig.normalized()
        repository.updateState { it.copy(darken = normalized) }
    }

    fun setDarkenDimFactor(dimFactor: Float) {
        repository.updateState { state ->
            state.copy(
                darken = state.darken.copy(dimFactor = dimFactor).normalized()
            )
        }
    }

    fun togglePageAlreadyDark(pageIndex: Int, isDark: Boolean) {
        val updated = appState.value.pages.map {
            if (it.pageIndex == pageIndex) it.copy(isAlreadyDark = isDark) else it
        }
        repository.updateState { it.copy(pages = updated) }
    }

    fun exportBackupToFolder(folderUri: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            onResult(repository.exportToFolder(folderUri))
        }
    }

    fun importBackup(input: InputStream, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val success = try {
                input.use { repository.importFromZip(it) }
            } catch (e: Exception) {
                Log.e("WallpaperViewModel", "Failed to restore backup", e)
                false
            }
            if (success) checkStatus()
            onResult(success)
        }
    }

    fun setBackupFolder(folderUri: String?) {
        repository.updateState {
            it.copy(backupFolderPath = folderUri)
        }
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        repository.updateState {
            it.copy(autoBackupEnabled = enabled)
        }
    }

    fun setAppLanguage(languageTag: String) {
        val normalized = languageTag.ifBlank { WallpaperAppState.DEFAULT_APP_LANGUAGE }
        AppLocalePrefs.saveLanguageTag(getApplication(), normalized)
        repository.updateState {
            it.copy(appLanguage = normalized)
        }
    }

    fun clearDiagnosticsHistory() {
        WallpaperDiagnosticsRecorder.clearHistory()
    }

    fun exportDiagnosticsTrace(uri: Uri, onResult: (Boolean) -> Unit) {
        val trace = WallpaperDiagnosticsRecorder.exportLatestTrace()
        if (trace == null) {
            onResult(false)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val success = runCatching {
                val output = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                    ?: error("Could not open destination for writing")
                output.use { stream ->
                    stream.write(trace.toByteArray(Charsets.UTF_8))
                }
            }.isSuccess
            withContext(Dispatchers.Main) {
                onResult(success)
            }
        }
    }

    fun getDefaultEditorPreviewSplitFraction(): Float =
        repository.getEditorPreviewSplitFraction()

    fun setDefaultEditorPreviewSplitFraction(fraction: Float) {
        repository.saveEditorPreviewSplitFraction(fraction)
    }

    fun resetDefaultEditorPreviewSplitFraction() {
        repository.resetEditorPreviewSplitFraction()
    }

    fun getDefaultEditorFullPreview(): Boolean =
        repository.getEditorDefaultFullPreview()

    fun setDefaultEditorFullPreview(fullPreview: Boolean) {
        repository.saveEditorDefaultFullPreview(fullPreview)
    }

    fun resetDefaultEditorFullPreview() {
        repository.resetEditorDefaultFullPreview()
    }

    fun applyWallpaperIntent(context: Context) {
        // Retained for existing editor UI call sites. Rendering is always hosted by Takeover.
        _isWallpaperActive.value = true
    }
}
