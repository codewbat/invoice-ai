package com.invoiceai.domain

/** Repository result. The repository never throws to the UI. */
sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Err(val error: UiError) : Outcome<Nothing>
}

inline fun <T, R> Outcome<T>.map(transform: (T) -> R): Outcome<R> = when (this) {
    is Outcome.Ok -> Outcome.Ok(transform(value))
    is Outcome.Err -> this
}

inline fun <T> Outcome<T>.onOk(block: (T) -> Unit): Outcome<T> = also { if (it is Outcome.Ok) block(it.value) }

inline fun <T> Outcome<T>.onErr(block: (UiError) -> Unit): Outcome<T> = also { if (it is Outcome.Err) block(it.error) }

fun <T> Outcome<T>.getOrNull(): T? = (this as? Outcome.Ok)?.value
