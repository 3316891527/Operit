package com.ai.assistance.operit.ui.main

import com.ai.assistance.operit.integrations.files.ExternalFileRequest

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Singleton to handle shared files from external apps
 * Manages the state flow of shared file URIs between MainActivity and AIChatScreen
 */
object SharedFileHandler {
    internal val externalOpen = MutableStateFlow<ExternalFileRequest?>(null)

    private val _sharedFiles = MutableStateFlow<List<Uri>?>(null)
    val sharedFiles: StateFlow<List<Uri>?> = _sharedFiles
    private val _sharedFileText = MutableStateFlow<String?>(null)
    val sharedFileText: StateFlow<String?> = _sharedFileText
    private val _sharedText = MutableStateFlow<String?>(null)
    val sharedText: StateFlow<String?> = _sharedText
    
    /**
     * Set the shared files to be processed
     */
    internal var attachmentOnly = false
        private set

    fun setSharedFiles(uris: List<Uri>, text: String? = null, attachmentOnly: Boolean = false) {
        this.attachmentOnly = attachmentOnly
        _sharedFileText.value = text
        _sharedFiles.value = uris
    }

    fun setSharedText(text: String) {
        _sharedText.value = text
    }

    /**
     * Clear the shared files after processing
     */
    fun clearSharedFiles() {
        attachmentOnly = false
        _sharedFiles.value = null
        _sharedFileText.value = null
    }

    fun clearSharedText() {
        _sharedText.value = null
    }
}

