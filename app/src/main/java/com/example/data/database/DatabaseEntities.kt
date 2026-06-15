package com.example.data.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "chat_sessions")
data class ChatSession(
    @PrimaryKey val id: String,
    val title: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "chat_messages")
data class ChatMessage(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val role: String, // "user" or "model"
    val text: String,
    val imagePath: String? = null, // Path to local generated or uploaded image
    val isImageResponse: Boolean = false, // True if the message represents an AI-generated art response
    val timestamp: Long = System.currentTimeMillis()
)
