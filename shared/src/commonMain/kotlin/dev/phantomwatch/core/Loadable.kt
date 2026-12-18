package dev.phantomwatch.core

// loading carries the last ready value so a refresh keeps the old list on screen
sealed interface Loadable<out T> {
    data class Loading<T>(val previous: T? = null) : Loadable<T>

    data class Ready<T>(val value: T) : Loadable<T>

    data class Err(val cause: String? = null) : Loadable<Nothing>
}

val <T> Loadable<T>.valueOrNull: T?
    get() = when (this) {
        is Loadable.Loading -> previous
        is Loadable.Ready -> value
        is Loadable.Err -> null
    }

fun <T> Loadable<T>.loading(): Loadable.Loading<T> = Loadable.Loading(valueOrNull)
