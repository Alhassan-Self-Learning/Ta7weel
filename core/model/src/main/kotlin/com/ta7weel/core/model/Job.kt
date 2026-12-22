package com.ta7weel.core.model

// The database stores the names of these values, so renaming one needs a migration.

enum class JobKind { Conversion, Download }

/** Only the job system moves a job from one state to another. */
enum class JobState { Queued, Waiting, Running, Paused, Verifying, Done, Failed, Cancelled }

/** Why a job waits, pauses or fails. Each one becomes a message with one action. */
enum class ErrorCode {
    NoConnection,
    WaitingForWifi,
    LinkExpired,
    SignInNeeded,
    RestrictedPlatform,
    ProtectedStream,
    NotEnoughSpace,
    UnsupportedFormat,
    DamagedFile,
    StoppedByPhone,

    /** The shared or picked file was deleted, or its permission has ended. */
    InputUnreadable,

    /** The result is fine, but the phone would not store it. */
    CannotSave,
    Unknown
}
