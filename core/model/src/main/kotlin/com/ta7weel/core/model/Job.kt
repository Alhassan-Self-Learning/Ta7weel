package com.ta7weel.core.model

// The database stores the names of these values, so renaming one needs a migration.

enum class JobKind { Conversion, Download }

/** Only the job system moves a job from one state to another. */
enum class JobState { Queued, Waiting, Running, Paused, Verifying, Done, Failed, Cancelled }

/** Why a job waits, pauses or fails. Each one becomes a message with one action. */
enum class ErrorCode {
    NoConnection,
    WaitingForWifi,

    /** The site does not give the file under this address, any more or at all. */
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
    Unknown,

    /** The phone is very hot. Work continues when it has cooled down. */
    TooHot,

    /** Android lets background work run for six hours a day. Opening the app starts a new count. */
    TimeLimit,

    /** The picture has more pixels than this phone or the new format can take. A smaller size works. */
    TooLarge,

    /** The site does not answer, or not properly. Another try can help. */
    ServerProblem,

    /** The address leads to the phone itself or into a private network. */
    PrivateAddress,

    /** The way to the site is not encrypted and the user has not agreed to that, or its certificate is wrong. */
    InsecureLink,

    /** There is a web page or a message instead of a file. */
    NotAFile,

    /** An app or another program. */
    UnsafeFile,

    /** A broadcast that is still going on, so it has no end. */
    LiveStream,

    /** The PDF is locked. Ta7weel never stores a password, so it is gone when the app was closed. */
    PasswordNeeded,

    /** The PDF opens, but its author does not allow this without another password. */
    NotAllowed,

    /** The pages of the PDF are only pictures, such as scans. */
    NoText,

    /** Only the sound was asked for, and there is none. */
    NoSound
}

/** Something about a finished file that is not what was asked for. The file itself is fine. */
enum class ResultNote {
    /** The phone could not write the chosen video format, so this one is H.264. */
    SavedAsH264,

    /** The phone could not write HDR, so the colours are in the standard range. */
    StandardColors,

    /** The phone cannot write a video this large, so this one has fewer pixels. */
    SmallerPicture
}

/** Why a file could not go to the folder the user picked. */
enum class FolderProblem {
    /** The permission was taken back, or did not survive a reinstall. */
    AccessLost,

    /** Deleted, renamed, or on a card that is not in the phone. */
    NotFound,
    ReadOnly,
    Full,
    CannotWrite
}
