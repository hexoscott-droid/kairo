package com.kairo.android.control.actions

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.view.KeyEvent
import java.util.Locale

/**
 * Real multimedia controls through AudioManager and media key events.
 * KAIRO never changes protected system settings silently.
 */
class MediaController(private val context: Context) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val maxMusic = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    fun currentVolume(): String {
        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val percent = (current * 100) / maxMusic
        val muted = audio.isStreamMute(AudioManager.STREAM_MUSIC)
        return if (muted) "O som multimedia esta em silencio."
        else "O volume multimedia esta em $percent por cento."
    }

    fun setVolume(target: String): Result<String> {
        val norm = target.trim().lowercase(Locale.ROOT)
        return try {
            when {
                norm in setOf("aumentar", "subir", "mais") -> {
                    val next = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) + 1)
                        .coerceAtMost(maxMusic)
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                    Result.success("Volume aumentado para ${(next * 100) / maxMusic} por cento.")
                }
                norm in setOf("baixar", "diminuir", "menos") -> {
                    val next = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) - 1)
                        .coerceAtLeast(0)
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                    Result.success("Volume baixado para ${(next * 100) / maxMusic} por cento.")
                }
                norm in setOf("silenciar", "mudo", "silencio") -> {
                    audio.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_MUTE,
                        0
                    )
                    Result.success("Som multimedia em silencio.")
                }
                norm in setOf("maximo", "max") -> {
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, maxMusic, 0)
                    Result.success("Volume no maximo.")
                }
                norm in setOf("normal", "tocar") -> {
                    audio.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_UNMUTE,
                        0
                    )
                    Result.success("Som multimedia ativado.")
                }
                else -> {
                    val percent = norm.removeSuffix("%").trim().toIntOrNull()
                        ?: return Result.failure(Exception("volume invalido: $target"))
                    if (percent !in 0..100) {
                        return Result.failure(Exception("volume invalido: $target"))
                    }
                    val level = ((percent * maxMusic) / 100).coerceIn(0, maxMusic)
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0)
                    Result.success("Volume definido para $percent por cento.")
                }
            }
        } catch (e: SecurityException) {
            Result.failure(Exception("o Android nao permitiu alterar o volume agora"))
        } catch (e: Exception) {
            Result.failure(Exception("nao consegui alterar o volume"))
        }
    }

    fun play(): Result<String> = sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, "A continuar a reproducao.")
    fun pause(): Result<String> = sendMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE, "Reproducao em pausa.")
    fun next(): Result<String> = sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, "A passar para a proxima faixa.")
    fun previous(): Result<String> = sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "A voltar para a faixa anterior.")

    private fun sendMediaKey(keyCode: Int, successText: String): Result<String> {
        return try {
            val down = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
            val up = KeyEvent(KeyEvent.ACTION_UP, keyCode)
            // dispatchMediaKeyEvent is the official AudioManager entry point.
            audio.dispatchMediaKeyEvent(down)
            audio.dispatchMediaKeyEvent(up)
            Result.success(successText)
        } catch (e: Exception) {
            Result.failure(Exception("o Android nao permitiu controlar a musica agora"))
        }
    }
}

/**
 * Opens official system settings screens. It never toggles Wi-Fi, Bluetooth
 * or other protected switches directly.
 */
class SettingsController(private val context: Context) {
    fun open(target: String): Result<String> {
        val norm = target.trim().lowercase(Locale.ROOT)
        val (action, label) = when {
            norm.contains("wifi") || norm.contains("wi-fi") || norm.contains("internet") ->
                Settings.ACTION_WIFI_SETTINGS to "definicoes de Wi-Fi"
            norm.contains("bluetooth") -> Settings.ACTION_BLUETOOTH_SETTINGS to "definicoes de Bluetooth"
            norm.contains("som") || norm.contains("volume") || norm.contains("audio") ->
                Settings.ACTION_SOUND_SETTINGS to "definicoes de som"
            norm.contains("ecra") || norm.contains("tela") || norm.contains("brilho") || norm.contains("visor") ->
                Settings.ACTION_DISPLAY_SETTINGS to "definicoes de ecra"
            norm.contains("local") || norm.contains("gps") ->
                Settings.ACTION_LOCATION_SOURCE_SETTINGS to "definicoes de localizacao"
            norm.contains("bateria") -> Settings.ACTION_BATTERY_SAVER_SETTINGS to "definicoes de bateria"
            norm.contains("acessibilidade") -> Settings.ACTION_ACCESSIBILITY_SETTINGS to "definicoes de acessibilidade"
            norm.contains("notifica") -> Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS to "acesso as notificacoes"
            norm.contains("dados") || norm.contains("rede") || norm.contains("movel") ->
                Settings.ACTION_DATA_ROAMING_SETTINGS to "definicoes de rede movel"
            norm.contains("app") || norm.contains("aplicac") ->
                Settings.ACTION_APPLICATION_SETTINGS to "definicoes de aplicacoes"
            norm.contains("idioma") || norm.contains("lingua") ->
                Settings.ACTION_LOCALE_SETTINGS to "definicoes de idioma"
            else -> Settings.ACTION_SETTINGS to "definicoes do Android"
        }
        return try {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Result.success("Abri as $label.")
        } catch (e: Exception) {
            Result.failure(Exception("o Android nao abriu as $label neste dispositivo"))
        }
    }
}

/** Real battery/connectivity state from Android system services. */
class ConnectivityAction(private val context: Context) {
    fun currentConnectivity(): String {
        val cm = context.getSystemService(ConnectivityManager::class.java)
            ?: return "Nao consegui ler a conectividade."
        val network = cm.activeNetwork ?: return "Sem ligacao a rede."
        val caps = cm.getNetworkCapabilities(network) ?: return "Sem ligacao a rede."
        val parts = ArrayList<String>()
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) parts.add("Wi-Fi")
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) parts.add("rede movel")
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) parts.add("cabo")
        val kind = if (parts.isEmpty()) "rede" else parts.joinToString(" e ")
        val internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return when {
            internet && validated -> "Ligado por $kind com acesso a Internet."
            internet -> "Ligado por $kind, mas sem confirmacao de Internet."
            else -> "Ligado por $kind, sem acesso a Internet."
        }
    }
}
