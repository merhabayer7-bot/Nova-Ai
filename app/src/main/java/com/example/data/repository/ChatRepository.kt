package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.data.api.*
import com.example.data.database.ChatDao
import com.example.data.database.ChatMessage
import com.example.data.database.ChatSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class ChatRepository(
    private val context: Context,
    private val chatDao: ChatDao
) {
    val allSessions: Flow<List<ChatSession>> = chatDao.getAllSessions()

    fun getMessagesFlow(sessionId: String): Flow<List<ChatMessage>> =
        chatDao.getMessagesForSessionFlow(sessionId)

    suspend fun createNewSession(title: String): ChatSession = withContext(Dispatchers.IO) {
        val session = ChatSession(
            id = UUID.randomUUID().toString(),
            title = title,
            createdAt = System.currentTimeMillis()
        )
        chatDao.insertSession(session)
        session
    }

    suspend fun insertMessage(message: ChatMessage) = withContext(Dispatchers.IO) {
        chatDao.insertMessage(message)
    }

    suspend fun updateSessionTitle(sessionId: String, title: String) = withContext(Dispatchers.IO) {
        chatDao.updateSessionTitle(sessionId, title)
    }

    suspend fun deleteSession(sessionId: String) = withContext(Dispatchers.IO) {
        chatDao.deleteMessagesForSession(sessionId)
        chatDao.deleteSession(sessionId)
    }

    /**
     * Sends message to Gemini 3.5 Flash for chat with conversation history memory.
     * Optionally takes a base64 encoded image if the user is analyzing an image.
     */
    suspend fun sendChatMessage(
        sessionId: String,
        userPrompt: String,
        inputImageBase64: String? = null,
        inputImageMimeType: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            // 1. Get entire conversation history for context (memory)
            val history = chatDao.getMessagesForSession(sessionId)

            // 2. Build parts for current message
            val currentParts = mutableListOf<Part>()
            currentParts.add(Part(text = userPrompt))
            if (inputImageBase64 != null && inputImageMimeType != null) {
                currentParts.add(Part(inlineData = InlineData(mimeType = inputImageMimeType, data = inputImageBase64)))
            }

            // 3. Build contents array with previous conversation history
            val contentsList = mutableListOf<Content>()
            
            // Map history excluding images to avoid huge payload size and keep it memory-efficient
            for (msg in history) {
                // Skip if it's an image response as we only want to keep the conversation text thread context
                if (msg.isImageResponse) continue
                contentsList.add(
                    Content(
                        role = if (msg.role == "user") "user" else "model",
                        parts = listOf(Part(text = msg.text))
                    )
                )
            }

            // Add current message to the list
            contentsList.add(Content(role = "user", parts = currentParts))

            // 4. Set prompt/system instructions helper
            val systemInstruction = Content(
                parts = listOf(Part(text = "Senin adın Nova AI. Gemini 3.5'i kullanan, hafızası ve her konuda bilgisi mükemmel, son derece zeki, profesyonel, yardımsever ve Türkçe dilinde yanıt veren bir yapay zeka asistanısın. Kullanıcı ile kurduğun dostane ve minimalist iletişimi asla kaybetme."))
            )

            val request = GenerateContentRequest(
                contents = contentsList,
                systemInstruction = systemInstruction,
                generationConfig = GenerationConfig(temperature = 0.7f)
            )

            // Obtain API key from BuildConfig (configured via android-secret-management / .env)
            val apiKey = BuildConfig.GEMINI_API_KEY
            if (apiKey.isEmpty() || apiKey == "MY_GEMINI_API_KEY") {
                return@withContext Result.failure(Exception("API Key eksik! Lütfen Google AI Studio Secrets ayarlarından API anahtarınızı ekleyin."))
            }

            // Send request to gemini-3.5-flash
            val response = RetrofitClient.service.generateContent(
                model = "gemini-3.5-flash",
                apiKey = apiKey,
                request = request
            )

            val modelResponseText = response.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text
                ?: response.error?.message
                ?: "Cevap üretilemedi."

            if (response.error != null) {
                return@withContext Result.failure(Exception(response.error.message ?: "Gemini Hatası"))
            }

            // Save assistant reply to the database
            val responseMessage = ChatMessage(
                sessionId = sessionId,
                role = "model",
                text = modelResponseText,
                timestamp = System.currentTimeMillis()
            )
            chatDao.insertMessage(responseMessage)

            Result.success(modelResponseText)
        } catch (e: Exception) {
            Log.e("ChatRepository", "Send chat message error", e)
            Result.failure(e)
        }
    }

    /**
     * Generates a spectacular AI art piece using gemini-2.5-flash-image.
     * Parses the resulting base64 image and writes it locally to storage.
     */
    suspend fun generateArtImage(
        sessionId: String,
        prompt: String,
        aspectRatio: String = "1:1",
        imageSize: String = "1K"
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val apiKey = BuildConfig.GEMINI_API_KEY
            if (apiKey.isEmpty() || apiKey == "MY_GEMINI_API_KEY") {
                return@withContext Result.failure(Exception("API Key eksik! Lütfen Google AI Studio Secrets ayarlarından API anahtarınızı ekleyin."))
            }

            // Formulate prompt with high aesthetic specifications
            val enhancedPrompt = "$prompt, beautiful aesthetic, minimalist art, conceptual digital illustration, high dynamic range, masterpiece"

            val request = GenerateContentRequest(
                contents = listOf(
                    Content(parts = listOf(Part(text = enhancedPrompt)))
                ),
                generationConfig = GenerationConfig(
                    imageConfig = ImageConfig(aspectRatio = aspectRatio, imageSize = imageSize),
                    responseModalities = listOf("TEXT", "IMAGE")
                )
            )

            // Call the image model
            val response = RetrofitClient.service.generateContent(
                model = "gemini-2.5-flash-image",
                apiKey = apiKey,
                request = request
            )

            if (response.error != null) {
                return@withContext Result.failure(Exception(response.error.message ?: "Görsel Üretim Hatası"))
            }

            // Extract the generated image multipart from the response candidate parts
            val candidate = response.candidates?.firstOrNull()
            val imagePart = candidate?.content?.parts?.firstOrNull { it.inlineData != null }
            val imageBase64 = imagePart?.inlineData?.data

            if (imageBase64.isNullOrEmpty()) {
                val errorMsg = candidate?.content?.parts?.firstOrNull()?.text ?: "Yapay zeka görsel üretimi desteklemedi veya boş yanıt döndürdü."
                return@withContext Result.failure(Exception(errorMsg))
            }

            // Decode image and save to app space
            val successFilePath = saveBase64ImageToLocal(imageBase64)
                ?: return@withContext Result.failure(Exception("Görsel çözümlenip yerel depolamaya kaydedilemedi."))

            // Save visual art response to DB
            val responseMessage = ChatMessage(
                sessionId = sessionId,
                role = "model",
                text = "İşte hayalindeki görsel: \"$prompt\"",
                imagePath = successFilePath,
                isImageResponse = true,
                timestamp = System.currentTimeMillis()
            )
            chatDao.insertMessage(responseMessage)

            Result.success(successFilePath)
        } catch (e: Exception) {
            Log.e("ChatRepository", "Generate art image error", e)
            Result.failure(e)
        }
    }

    /**
     * Decodes Base64 to bitmap and stores it locally inside internal files dir.
     * Returns the absolute path of the saved file.
     */
    private fun saveBase64ImageToLocal(base64Str: String): String? {
        return try {
            val byteArray = Base64.decode(base64Str, Base64.DEFAULT)
            val bitmap = BitmapFactory.decodeByteArray(byteArray, 0, byteArray.size) ?: return null
            
            val filename = "art_${UUID.randomUUID()}.jpg"
            val file = File(context.filesDir, filename)
            
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            file.absolutePath
        } catch (e: Exception) {
            Log.e("ChatRepository", "saveBase64ImageToLocal error", e)
            null
        }
    }

    /**
     * Converts Uri/Bitmap chosen by user to Base64 string for multimodal queries.
     */
    fun convertUriToBase64(uri: Uri): Pair<String, String>? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                val bitmap = BitmapFactory.decodeStream(inputStream) ?: return null
                // Scale down bitmap to be friendly to bandwidth and context window
                val maxDimension = 800
                val width = bitmap.width
                val height = bitmap.height
                val scaledBitmap = if (width > maxDimension || height > maxDimension) {
                    val ratio = width.toFloat() / height.toFloat()
                    val newWidth = if (ratio > 1) maxDimension else (maxDimension * ratio).toInt()
                    val newHeight = if (ratio > 1) (maxDimension / ratio).toInt() else maxDimension
                    Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
                } else {
                    bitmap
                }

                val outputStream = ByteArrayOutputStream()
                scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 75, outputStream)
                val bytes = outputStream.toByteArray()
                
                // Save original to files dir so we can render it in the chat timeline correctly
                val localInputFile = File(context.filesDir, "input_${UUID.randomUUID()}.jpg")
                FileOutputStream(localInputFile).use { out ->
                    out.write(bytes)
                }

                val b64Encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
                Pair(b64Encoded, localInputFile.absolutePath)
            }
        } catch (e: Exception) {
            Log.e("ChatRepository", "convertUriToBase64 error", e)
            null
        }
    }
}
