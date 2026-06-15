package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.database.AppDatabase
import com.example.data.database.ChatMessage
import com.example.data.database.ChatSession
import com.example.data.repository.ChatRepository
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getDatabase(application)
    private val repository = ChatRepository(application, database.chatDao())

    // All historic chat sessions flow
    val allSessions: StateFlow<List<ChatSession>> = repository.allSessions
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Current selected session
    private val _currentSession = MutableStateFlow<ChatSession?>(null)
    val currentSession: StateFlow<ChatSession?> = _currentSession.asStateFlow()

    // Current session messages
    val currentMessages: StateFlow<List<ChatMessage>> = _currentSession
        .flatMapLatest { session ->
            if (session != null) {
                repository.getMessagesFlow(session.id)
            } else {
                flowOf(emptyList())
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // UI inputs state
    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    // Selection of local image to analyze
    private val _selectedImageUri = MutableStateFlow<Uri?>(null)
    val selectedImageUri: StateFlow<Uri?> = _selectedImageUri.asStateFlow()

    private val _selectedImagePath = MutableStateFlow<String?>(null)
    val selectedImagePath: StateFlow<String?> = _selectedImagePath.asStateFlow()

    // Mode: False = Chat, True = AI Art Studio
    private val _isGenerationMode = MutableStateFlow(false)
    val isGenerationMode: StateFlow<Boolean> = _isGenerationMode.asStateFlow()

    // Loading & error state
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    init {
        // Automatically check if sessions exist, if empty create one, else select the most recent
        viewModelScope.launch {
            allSessions.collectLatest { sessions ->
                if (_currentSession.value == null) {
                    if (sessions.isEmpty()) {
                        val defaultSession = repository.createNewSession("Nova AI Sohbeti ✨")
                        _currentSession.value = defaultSession
                    } else {
                        _currentSession.value = sessions.first()
                    }
                }
            }
        }
    }

    fun selectSession(session: ChatSession) {
        _currentSession.value = session
    }

    fun updateInputText(text: String) {
        _inputText.value = text
    }

    fun selectImage(uri: Uri?) {
        _selectedImageUri.value = uri
        if (uri != null) {
            val response = repository.convertUriToBase64(uri)
            if (response != null) {
                _selectedImagePath.value = response.second
            } else {
                _selectedImagePath.value = null
            }
        } else {
            _selectedImagePath.value = null
        }
    }

    fun toggleMode() {
        _isGenerationMode.value = !_isGenerationMode.value
        _errorMessage.value = null
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun createNewSession() {
        viewModelScope.launch {
            try {
                val num = (allSessions.value.size + 1)
                val session = repository.createNewSession("Yeni Sohbet #$num ✨")
                _currentSession.value = session
            } catch (e: Exception) {
                Log.e("ChatViewModel", "createNewSession error", e)
                _errorMessage.value = "Yeni sohbet odası kurulamadı: ${e.localizedMessage}"
            }
        }
    }

    fun deleteSession(session: ChatSession) {
        viewModelScope.launch {
            try {
                repository.deleteSession(session.id)
                if (_currentSession.value?.id == session.id) {
                    _currentSession.value = null
                }
            } catch (e: Exception) {
                _errorMessage.value = "Konuşma silinemedi: ${e.localizedMessage}"
            }
        }
    }

    fun renameSession(session: ChatSession, newTitle: String) {
        val cleanTitle = newTitle.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            try {
                repository.updateSessionTitle(session.id, cleanTitle)
            } catch (e: Exception) {
                _errorMessage.value = "Konuşma ismi güncellenemedi: ${e.localizedMessage}"
            }
        }
    }

    fun sendMessage() {
        val prompt = _inputText.value.trim()
        val isArtMode = _isGenerationMode.value

        if (prompt.isEmpty()) return

        val activeSession = _currentSession.value ?: return

        _isLoading.value = true
        _errorMessage.value = null
        _inputText.value = ""

        viewModelScope.launch {
            try {
                if (isArtMode) {
                    // Save user intent message
                    val userMessage = ChatMessage(
                        sessionId = activeSession.id,
                        role = "user",
                        text = "Görsel üret: \"$prompt\"",
                        timestamp = System.currentTimeMillis()
                    )
                    repository.insertMessage(userMessage)

                    // Update session title dynamically if default title
                    if (activeSession.title.startsWith("Yeni Sohbet") || activeSession.title.startsWith("Nova AI")) {
                        repository.updateSessionTitle(activeSession.id, "🎨 $prompt")
                    }

                    // Call Art model
                    val result = repository.generateArtImage(activeSession.id, prompt)
                    if (result.isFailure) {
                        _errorMessage.value = "Sanat üretimi başarısız: " + result.exceptionOrNull()?.localizedMessage
                    }
                } else {
                    // Chat mode
                    val selectedImageBytes = _selectedImageUri.value?.let { uri ->
                        repository.convertUriToBase64(uri)
                    }

                    // Save user message to database
                    val userMessage = ChatMessage(
                        sessionId = activeSession.id,
                        role = "user",
                        text = prompt,
                        imagePath = selectedImageBytes?.second,
                        timestamp = System.currentTimeMillis()
                    )
                    repository.insertMessage(userMessage)

                    // Clear currently selected input image
                    _selectedImageUri.value = null
                    _selectedImagePath.value = null

                    // Update session title dynamically based on prompt
                    if (activeSession.title.startsWith("Yeni Sohbet") || activeSession.title.startsWith("Nova AI")) {
                        val shortenedTitle = if (prompt.length > 20) prompt.take(18) + "..." else prompt
                        repository.updateSessionTitle(activeSession.id, shortenedTitle)
                    }

                    // Query Gemini API with prompt
                    val result = repository.sendChatMessage(
                        sessionId = activeSession.id,
                        userPrompt = prompt,
                        inputImageBase64 = selectedImageBytes?.first,
                        inputImageMimeType = "image/jpeg"
                    )

                    if (result.isFailure) {
                        _errorMessage.value = "Nova cevap veremedi: " + result.exceptionOrNull()?.localizedMessage
                    }
                }
            } catch (e: Exception) {
                Log.e("ChatViewModel", "sendMessage error", e)
                _errorMessage.value = "Bağlantı Hatası: ${e.localizedMessage}"
            } finally {
                _isLoading.value = false
            }
        }
    }
}
