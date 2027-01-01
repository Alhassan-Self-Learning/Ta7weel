package com.ta7weel.core.network

import com.ta7weel.core.model.ErrorCode
import java.io.IOException
import kotlin.time.Duration

/** Why a request did not give what was asked for. [code] is what the user is told. */
class WebProblem(
    val code: ErrorCode,
    message: String,
    /** Another try can succeed, without the user doing anything. */
    val canRetry: Boolean = false,
    /** The connection is in trouble, and not the file. That can last for a while, and says nothing about the link. */
    val isPassing: Boolean = false,
    /** How long the server wants to be left alone. */
    val retryAfter: Duration? = null,
    /** The address that was refused, when it is not the one that was asked for. */
    val address: String? = null,
    cause: Throwable? = null
) : IOException(message, cause)

/** Decides about every address before it is contacted, also about each one that a server redirects to. */
fun interface AddressGuard {
    /** Null when [address] may be contacted, or else the reason why not. */
    fun refuse(address: String): ErrorCode?
}
