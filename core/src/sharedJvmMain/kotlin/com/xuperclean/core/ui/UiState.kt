package com.xuperclean.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** Estado asíncrono simple para pantallas (sin ViewModel: menos dependencias y objetos). */
public sealed interface UiState<out T> {
    public data object Loading : UiState<Nothing>
    public data class Ready<T>(val value: T) : UiState<T>
    public data class Error(val message: String) : UiState<Nothing>
}

/**
 * Traduce el mensaje crudo de una excepción a un texto humano para pantalla. Nunca
 * se muestra la excepción tal cual (lleva códigos internos, URLs y textos de OkHttp/
 * del portal que no dicen nada en un salón). Los casos conocidos se explican en
 * claro; el resto cae a un genérico accionable con «Reintentar».
 */
public fun textoErrorAmable(message: String?): String = when {
    message.isNullOrBlank() ->
        "No se pudo cargar el contenido. Comprueba tu conexión e inténtalo de nuevo."
    message.contains("retiró esta versión", ignoreCase = true) ||
        message.contains("dejó de usarse", ignoreCase = true) ->
        "Esta versión de la app ya no está activa en el portal. Actualiza la aplicación para seguir viendo."
    message.contains("timeout", ignoreCase = true) ||
        message.contains("timed out", ignoreCase = true) ->
        "La conexión tardó demasiado en responder. Inténtalo de nuevo."
    message.contains("Unable to resolve host", ignoreCase = true) ||
        message.contains("UnknownHostException", ignoreCase = true) ||
        message.contains("failed to connect", ignoreCase = true) ||
        message.contains("Connection refused", ignoreCase = true) ->
        "Sin conexión a internet. Comprueba tu red e inténtalo de nuevo."
    else ->
        "No se pudo cargar el contenido. Inténtalo de nuevo."
}

/**
 * Carga un valor asíncrono con la clave dada; sin reintentos automáticos.
 *
 * [inicial] devuelve una copia fresca de la caché del repositorio si existe: con
 * semilla la pantalla muestra el contenido al instante (sin destello de «Cargando»
 * al volver del reproductor o al cambiar de pestaña) y el [fetch] de abajo la
 * revalida en segundo plano. Si la revalidación falla, se conserva la copia.
 */
@Composable
public fun <T> rememberAsync(
    key: Any?,
    inicial: (() -> T?)? = null,
    fetch: suspend () -> T,
): UiState<T> {
    val semilla = remember(key) { inicial?.invoke() }
    var state by remember(key) {
        mutableStateOf<UiState<T>>(
            if (semilla != null) UiState.Ready(semilla) else UiState.Loading,
        )
    }
    LaunchedEffect(key) {
        try {
            state = UiState.Ready(fetch())
        } catch (e: Exception) {
            // Si había semilla de caché, se conserva: stale-better-que-nada.
            if (state !is UiState.Ready) {
                state = UiState.Error(e.message ?: "Error inesperado")
            }
        }
    }
    return state
}
