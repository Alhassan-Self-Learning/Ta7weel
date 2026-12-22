package com.ta7weel.core.files

import android.system.ErrnoException
import android.system.OsConstants
import com.ta7weel.core.model.ErrorCode
import java.io.IOException

/** A file could not be read, prepared or saved. [code] is what the user is told. */
open class FileProblem(val code: ErrorCode, message: String, cause: Throwable? = null) : IOException(message, cause)

/** [freeBytes] is what Ta7weel may still use, which is less than what the phone reports. */
class NotEnoughSpace(val neededBytes: Long, val freeBytes: Long, cause: Throwable? = null) :
    FileProblem(ErrorCode.NotEnoughSpace, "Needs $neededBytes bytes, $freeBytes free", cause)

/** True when a write failed because the phone is full. */
fun Throwable.isStorageFull(): Boolean =
    generateSequence(this) { it.cause }.take(10).any { it is ErrnoException && it.errno == OsConstants.ENOSPC }
