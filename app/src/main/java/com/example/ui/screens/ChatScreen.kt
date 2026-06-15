package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.database.ChatMessage
import com.example.data.database.ChatSession
import com.example.ui.theme.*
import com.example.ui.viewmodel.ChatViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current

    // Observe ViewModel State
    val sessions by viewModel.allSessions.collectAsStateWithLifecycle()
    val currentSession by viewModel.currentSession.collectAsStateWithLifecycle()
    val messages by viewModel.currentMessages.collectAsStateWithLifecycle()
    val inputText by viewModel.inputText.collectAsStateWithLifecycle()
    val selectedImageUri by viewModel.selectedImageUri.collectAsStateWithLifecycle()
    val isGenerationMode by viewModel.isGenerationMode.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()

    // Initialize Text to Speech (TTS)
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    var isTtsReady by remember { mutableStateOf(false) }

    DisposableEffect(context) {
        val speech = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                isTtsReady = true
                tts?.language = Locale("tr", "TR")
            }
        }
        tts = speech
        onDispose {
            speech.stop()
            speech.shutdown()
        }
    }

    fun speak(text: String) {
        if (isTtsReady) {
            // Strip markdown chars from text before reading for a cleaner voice output
            val cleanText = text
                .replace(Regex("[*#_`~]"), "")
                .replace(Regex("https?://\\S+"), "link")
            tts?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, "nova_tts")
        } else {
            Toast.makeText(context, "Ses okuyucu henüz hazır değil.", Toast.LENGTH_SHORT).show()
        }
    }

    // Speech Recognition Launcher (Voice Commands as requested!)
    val speechRecognizerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spokenText = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spokenText.isNullOrEmpty()) {
                viewModel.updateInputText(spokenText)
                Toast.makeText(context, "Algılandı: $spokenText", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun triggerVoiceCommand() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR") // Turkish Voice Command
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Nova AI sizi dinliyor...")
            }
            speechRecognizerLauncher.launch(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "Cihazınızda ses tanıma özelliği desteklenmiyor.", Toast.LENGTH_LONG).show()
        }
    }

    // Image Picker Launcher (Multimodal Input as requested!)
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        viewModel.selectImage(uri)
    }

    // UI Drawer state
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    // Auto scroll down when messages arrive
    LaunchedEffect(messages.size, isLoading) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    // Error Dialog
    errorMessage?.let { error ->
        AlertDialog(
            onDismissRequest = { viewModel.clearError() },
            title = { Text("Nova AI Bilgi", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold) },
            text = { Text(error) },
            confirmButton = {
                TextButton(onClick = { viewModel.clearError() }) {
                    Text("Tamam")
                }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    // Modern Navigation Drawer wrapping entire screen
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = DarkSurface,
                modifier = Modifier.width(300.dp)
            ) {
                Spacer(modifier = Modifier.height(24.dp))
                
                // Drawer Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(
                                Color.Black,
                                circleShape()
                            )
                            .border(1.dp, PrimaryCyan.copy(alpha = 0.3f), circleShape()),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "Nova",
                            tint = PrimaryCyan,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Nova AI",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = PrimaryCyan
                        )
                        Text(
                            text = "Hafıza & Sanat Suite",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Divider(modifier = Modifier.padding(vertical = 8.dp), color = DarkSurfaceVariant)

                // Create New Session action
                OutlinedButton(
                    onClick = {
                        viewModel.createNewSession()
                        coroutineScope.launch { drawerState.close() }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .testTag("new_chat_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = PrimaryCyan
                    ),
                    border = BorderStroke(1.dp, PrimaryCyan.copy(alpha = 0.5f))
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = "Add")
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Yeni Sohbet Başlat")
                }

                // Previous Sessions List
                Text(
                    text = "GEÇMİŞ KONUŞMALAR",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    items(sessions) { session ->
                        val isSelected = currentSession?.id == session.id
                        var isEditing by remember { mutableStateOf(false) }
                        var titleInput by remember { mutableStateOf(session.title) }

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .testTag("session_item_${session.id}"),
                            color = if (isSelected) DarkSurfaceVariant else Color.Transparent,
                            onClick = {
                                if (!isEditing) {
                                    viewModel.selectSession(session)
                                    coroutineScope.launch { drawerState.close() }
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (session.title.contains("🎨")) Icons.Default.Palette else Icons.Default.ChatBubbleOutline,
                                    contentDescription = "Session Icon",
                                    tint = if (isSelected) PrimaryCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))

                                if (isEditing) {
                                    OutlinedTextField(
                                        value = titleInput,
                                        onValueChange = { titleInput = it },
                                        modifier = Modifier.weight(1f),
                                        singleLine = true,
                                        textStyle = LocalTextStyle.current.copy(fontSize = 14.sp, color = Color.White),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                        keyboardActions = KeyboardActions(onDone = {
                                            viewModel.renameSession(session, titleInput)
                                            isEditing = false
                                        }),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = PrimaryCyan,
                                            unfocusedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    )
                                    IconButton(
                                        onClick = {
                                            viewModel.renameSession(session, titleInput)
                                            isEditing = false
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(Icons.Default.Check, "Save", tint = SecondaryTeal, modifier = Modifier.size(16.dp))
                                    }
                                } else {
                                    Text(
                                        text = session.title,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )

                                    if (isSelected) {
                                        // Edit Title Icon
                                        IconButton(
                                            onClick = { isEditing = true },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(Icons.Default.Edit, "Edit", tint = Color.Gray, modifier = Modifier.size(14.dp))
                                        }
                                        Spacer(modifier = Modifier.width(4.dp))
                                        // Delete Icon
                                        IconButton(
                                            onClick = { viewModel.deleteSession(session) },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, "Delete", tint = AccentMagenta.copy(alpha = 0.8f), modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Drawer Footer
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Nova v2.1 • Gemini Intel",
                    fontSize = 11.sp,
                    color = Color.Gray,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 24.dp)
                )
            }
        }
    ) {
        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = currentSession?.title ?: "Nova AI",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = Color.White
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .background(if (isLoading) AccentMagenta else SecondaryTeal, CircleShape)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (isLoading) "Düşünüyor..." else if (isGenerationMode) "Sanat Atölyesi" else "Aktif Sohbet",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = { coroutineScope.launch { drawerState.open() } },
                            modifier = Modifier.testTag("menu_button")
                        ) {
                            Icon(Icons.Default.Menu, "Menu", tint = Color.White)
                        }
                    },
                    actions = {
                        // Switch between Chat and Image Generation (AI Art Studio) Mode
                        IconButton(
                            onClick = { viewModel.toggleMode() },
                            modifier = Modifier.testTag("mode_toggle")
                        ) {
                            Icon(
                                imageVector = if (isGenerationMode) Icons.Default.ChatBubbleOutline else Icons.Default.Palette,
                                contentDescription = if (isGenerationMode) "Sohbete Geç" else "Sanata Geç",
                                tint = if (isGenerationMode) AccentMagenta else PrimaryCyan
                            )
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = DarkBackground
                    )
                )
            },
            containerColor = DarkBackground,
            modifier = modifier
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(DarkBackground)
            ) {
                // Main Dialog / Conversation Timeline
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    if (messages.isEmpty()) {
                        // Empty Chat onboarding state
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(80.dp)
                                    .background(
                                        Color.Black,
                                        CircleShape
                                    )
                                    .border(2.dp, PrimaryCyan.copy(alpha = 0.5f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = "Nova",
                                    tint = PrimaryCyan,
                                    modifier = Modifier.size(42.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(24.dp))
                            Text(
                                text = "Ben Nova AI",
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Gemini 3.5 zekası, zehir gibi hafıza ve yapay zeka sanat araçlarıyla her an yanındayım. Bana bir soru sor veya çizmemi istediğin hayalini anlat!",
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                lineHeight = 20.sp
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            
                            // Sample prompt chips
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Card(
                                    onClick = { viewModel.updateInputText("Siberpunk tarzında uçan kedi resmi üret") },
                                    colors = CardDefaults.cardColors(containerColor = DarkSurface),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Icon(Icons.Default.Palette, null, tint = AccentMagenta, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("Sanat Atölyesi", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                        Text("Siberpunk kedi resmi çiz", fontSize = 10.sp, color = Color.LightGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                Card(
                                    onClick = { viewModel.updateInputText("Neden gökyüzü mavidir?") },
                                    colors = CardDefaults.cardColors(containerColor = DarkSurface),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Icon(Icons.Default.Lightbulb, null, tint = PrimaryCyan, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text("Soru Cevap", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                        Text("Gökyüzü neden mavi?", fontSize = 10.sp, color = Color.LightGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    } else {
                        // Scrolling chat log
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(messages) { message ->
                                MessageBubble(
                                    message = message,
                                    onSpeakClicked = { speak(message.text) }
                                )
                            }
                            
                            if (isLoading) {
                                item {
                                    TypingIndicatorBubble()
                                }
                            }
                        }
                    }
                }

                // Chat Input / Action panel
                Surface(
                    color = DarkSurface,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    tonalElevation = 8.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        // Attached Input Image Preview (If selected)
                        AnimatedVisibility(
                            visible = selectedImageUri != null,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Row(
                                modifier = Modifier
                                    .padding(bottom = 12.dp)
                                    .fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(1.dp, PrimaryCyan, RoundedCornerShape(8.dp))
                                ) {
                                    AsyncImage(
                                        model = selectedImageUri,
                                        contentDescription = "Selected input image",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Görsel seçildi", fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                    Text("Nova bu görseli analiz edip cevaplayacak.", fontSize = 11.sp, color = Color.LightGray)
                                }
                                IconButton(onClick = { viewModel.selectImage(null) }) {
                                    Icon(Icons.Default.Close, "Cancel image", tint = AccentMagenta)
                                }
                            }
                        }

                        // Text input field row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Camera/Gallery Attachment Trigger (Visible in Chat Mode)
                            if (!isGenerationMode) {
                                IconButton(
                                    onClick = {
                                        imagePickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    modifier = Modifier
                                        .size(42.dp)
                                        .background(DarkSurfaceVariant, CircleShape)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AddPhotoAlternate,
                                        contentDescription = "Görsel Yükle",
                                        tint = PrimaryCyan,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                            }

                            // Dynamic Input Field
                            OutlinedTextField(
                                value = inputText,
                                onValueChange = { viewModel.updateInputText(it) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("chat_input"),
                                placeholder = {
                                    Text(
                                        text = if (isGenerationMode) "Hayalindeki tabloyu tarif et..." else "Nova'ya bir şeyler sorun...",
                                        fontSize = 14.sp,
                                        color = Color.LightGray.copy(alpha = 0.6f)
                                    )
                                },
                                singleLine = false,
                                maxLines = 4,
                                shape = RoundedCornerShape(24.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedContainerColor = DarkBackground,
                                    unfocusedContainerColor = DarkBackground,
                                    focusedBorderColor = if (isGenerationMode) AccentMagenta else PrimaryCyan,
                                    unfocusedBorderColor = DarkSurfaceVariant
                                ),
                                keyboardOptions = KeyboardOptions(
                                    imeAction = ImeAction.Send
                                ),
                                keyboardActions = KeyboardActions(
                                    onSend = {
                                        if (inputText.isNotEmpty() && !isLoading) {
                                            viewModel.sendMessage()
                                            keyboardController?.hide()
                                        }
                                    }
                                )
                            )

                            Spacer(modifier = Modifier.width(8.dp))

                            // Action items: Microphone for Voice input, or Send button
                            if (inputText.isEmpty()) {
                                // Microphone icon for Voice Command input
                                IconButton(
                                    onClick = { triggerVoiceCommand() },
                                    modifier = Modifier
                                        .size(42.dp)
                                        .background(PrimaryCyan, CircleShape)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Mic,
                                        contentDescription = "Sesli Komut",
                                        tint = DarkBackground,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            } else {
                                // Send Button
                                IconButton(
                                    onClick = {
                                        viewModel.sendMessage()
                                        keyboardController?.hide()
                                    },
                                    enabled = !isLoading,
                                    modifier = Modifier
                                        .size(42.dp)
                                        .background(if (isGenerationMode) AccentMagenta else PrimaryCyan, CircleShape)
                                        .testTag("send_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Gönder",
                                        tint = DarkBackground,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// Single Message Bubble component mapping
@Composable
fun MessageBubble(
    message: ChatMessage,
    onSpeakClicked: () -> Unit
) {
    val isUser = message.role == "user"
    
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        if (!isUser) {
            // Bot Avatar
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .background(
                        Color.Black,
                        CircleShape
                    )
                    .border(1.dp, PrimaryCyan.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = "Nova",
                    tint = PrimaryCyan,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
        }

        Column(
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
            modifier = Modifier.weight(1f, fill = false)
        ) {
            // Main Bubble card styling
            Surface(
                shape = RoundedCornerShape(
                    topStart = 16.dp,
                    topEnd = 16.dp,
                    bottomStart = if (isUser) 16.dp else 2.dp,
                    bottomEnd = if (isUser) 2.dp else 16.dp
                ),
                color = if (isUser) DarkSurfaceVariant else DarkSurface,
                border = if (isUser) null else BorderStroke(1.dp, DarkSurfaceVariant),
                tonalElevation = 2.dp
            ) {
                Column(
                    modifier = Modifier.padding(12.dp)
                ) {
                    // Render message input attachment image if it exists
                    message.imagePath?.let { path ->
                        val file = File(path)
                        if (file.exists()) {
                            Box(
                                modifier = Modifier
                                    .padding(bottom = 8.dp)
                                    .sizeIn(maxWidth = 200.dp, maxHeight = 200.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            ) {
                                AsyncImage(
                                    model = file,
                                    contentDescription = "Visual attachment",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    // For AI Art Model image generation response
                    if (message.isImageResponse && message.imagePath != null) {
                        val file = File(message.imagePath)
                        Box(
                            modifier = Modifier
                                .padding(bottom = 8.dp)
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.dp, AccentMagenta, RoundedCornerShape(12.dp))
                        ) {
                            AsyncImage(
                                model = file,
                                contentDescription = "Generated AI art",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    // Message text content
                    Text(
                        text = message.text,
                        color = Color.White,
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                }
            }

            // Sub-actions: Speak Text button or timestamp
            Row(
                modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.timestamp)),
                    fontSize = 10.sp,
                    color = Color.Gray
                )
                if (!isUser && !message.isImageResponse) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Default.VolumeUp,
                        contentDescription = "Sesli Oku",
                        tint = PrimaryCyan.copy(alpha = 0.8f),
                        modifier = Modifier
                            .size(14.dp)
                            .clickable { onSpeakClicked() }
                    )
                }
            }
        }
    }
}

// Bouncing loading indicator bubble for real-time natural chat flow
@Composable
fun TypingIndicatorBubble() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .background(
                    Color.Black,
                    CircleShape
                )
                .border(1.dp, PrimaryCyan.copy(alpha = 0.4f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = "Nova",
                tint = PrimaryCyan,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        
        Surface(
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 2.dp),
            color = DarkSurface,
            tonalElevation = 2.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("Nova düşünüyor", fontSize = 12.sp, color = Color.LightGray)
                
                val infiniteTransition = rememberInfiniteTransition(label = "dots")
                val tOffset by infiniteTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = 3f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1200, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart
                    ),
                    label = "offset"
                )

                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (i in 0..2) {
                        val scale = when {
                            tOffset in i.toFloat()..(i + 1).toFloat() -> 1.5f
                            else -> 1f
                        }
                        Box(
                            modifier = Modifier
                                .size(4.dp)
                                .background(PrimaryCyan, CircleShape)
                        )
                    }
                }
            }
        }
    }
}

// Small helper constructor
private fun circleShape() = CircleShape
