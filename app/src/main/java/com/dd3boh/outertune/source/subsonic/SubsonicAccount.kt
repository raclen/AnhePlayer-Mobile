package com.dd3boh.outertune.source.subsonic

import kotlinx.serialization.Serializable

@Serializable
enum class SubsonicAuthMode {
    TOKEN,
    API_KEY,
}

@Serializable
data class SubsonicServerAccount(
    val id: String,
    val name: String,
    val baseUrl: String,
    val username: String,
    val secret: String,
    val authMode: SubsonicAuthMode = SubsonicAuthMode.TOKEN,
    val serverType: String = "",
    val serverVersion: String = "",
    val apiVersion: String = "1.16.1",
    val openSubsonic: Boolean = false,
    val extensions: Set<String> = emptySet(),
)
