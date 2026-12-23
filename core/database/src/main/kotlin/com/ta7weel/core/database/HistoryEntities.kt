package com.ta7weel.core.database

import androidx.room3.ColumnInfo
import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey
import androidx.room3.Relation
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.FolderProblem
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import com.ta7weel.core.model.ResultNote
import com.ta7weel.core.model.SearchText

// Times are milliseconds since 1970. The search columns fill themselves in. Changing any table needs a new
// version of the database, a migration and an exported schema.

/** Groups items that were shared or picked together. */
@Entity(tableName = "batch")
data class BatchEntity(
    @PrimaryKey val id: String,
    val title: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "search_title") val searchTitle: String = SearchText.normalize(title)
)

/** One conversion or download. The history is the jobs that have finished. */
@Entity(
    tableName = "job",
    foreignKeys = [
        ForeignKey(
            entity = BatchEntity::class,
            parentColumns = ["id"],
            childColumns = ["batch_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("batch_id"), Index("state"), Index("created_at"), Index("follows")]
)
data class JobEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "batch_id") val batchId: String? = null,
    val kind: JobKind,
    val state: JobState = JobState.Queued,
    val priority: Int = 0,
    /** Content address of the input. Null for a download. */
    @ColumnInfo(name = "input_uri") val inputUri: String? = null,
    @ColumnInfo(name = "input_name") val inputName: String,
    @ColumnInfo(name = "source_link") val sourceLink: String? = null,
    /** JSON with its own version number, written and read by the engine that runs the job. */
    val options: String,
    val attempt: Int = 0,
    @ColumnInfo(name = "error_code") val errorCode: ErrorCode? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "started_at") val startedAt: Long? = null,
    @ColumnInfo(name = "finished_at") val finishedAt: Long? = null,
    @ColumnInfo(name = "search_name") val searchName: String = SearchText.normalize(inputName),
    /** What the other app said. Null when it did not know. */
    @ColumnInfo(name = "input_size") val inputSize: Long? = null,
    @ColumnInfo(name = "source_format") val sourceFormat: FileFormat? = null,
    @ColumnInfo(name = "target_format") val targetFormat: FileFormat? = null,
    /** A failed try is repeated at this time. [attempt] counts the tries that failed. */
    @ColumnInfo(name = "retry_at") val retryAt: Long? = null,
    /** The user allowed mobile data for this one, whatever the setting says. */
    @ColumnInfo(name = "any_network", defaultValue = "0") val anyNetwork: Boolean = false,
    /** How often the app was killed while this job ran, since the user last started it. */
    @ColumnInfo(defaultValue = "0") val interruptions: Int = 0,
    /** Nothing about it is kept once it is done. */
    @ColumnInfo(name = "is_private", defaultValue = "0") val isPrivate: Boolean = false,
    /** The file changed on the server during the download, so it began again. */
    @ColumnInfo(defaultValue = "0") val restarted: Boolean = false,
    /** The download whose file this conversion gets. It cannot start before that one is done. */
    val follows: String? = null
)

/** Kept apart from [JobEntity], so that frequent writes do not refresh the whole list. */
@Entity(
    tableName = "job_progress",
    foreignKeys = [
        ForeignKey(
            entity = JobEntity::class,
            parentColumns = ["id"],
            childColumns = ["job_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class JobProgressEntity(
    @PrimaryKey @ColumnInfo(name = "job_id") val jobId: String,
    @ColumnInfo(name = "bytes_done") val bytesDone: Long,
    @ColumnInfo(name = "bytes_total") val bytesTotal: Long? = null,
    /** Null while no real percentage is known. */
    val percent: Int? = null,
    @ColumnInfo(name = "bytes_per_second") val bytesPerSecond: Long? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

/** What a download needs to continue later. Deleted when the job ends. */
@Entity(
    tableName = "transfer",
    foreignKeys = [
        ForeignKey(
            entity = JobEntity::class,
            parentColumns = ["id"],
            childColumns = ["job_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class TransferEntity(
    @PrimaryKey @ColumnInfo(name = "job_id") val jobId: String,
    @ColumnInfo(name = "staging_path") val stagingPath: String,
    @ColumnInfo(name = "e_tag") val eTag: String? = null,
    /** The date exactly as the server sent it, because it has to go back unchanged. */
    @ColumnInfo(name = "last_modified") val lastModified: String? = null,
    @ColumnInfo(name = "resolved_address") val resolvedAddress: String
)

/** A finished file. It outlives its job, so clearing the history leaves the library complete. */
@Entity(
    tableName = "output",
    foreignKeys = [
        ForeignKey(
            entity = JobEntity::class,
            parentColumns = ["id"],
            childColumns = ["job_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("job_id"), Index("created_at")]
)
data class OutputEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "job_id") val jobId: String?,
    val uri: String,
    val name: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    val size: Long,
    val width: Int? = null,
    val height: Int? = null,
    @ColumnInfo(name = "duration_ms") val durationMs: Long? = null,
    /** The user moved or deleted the file outside Ta7weel. */
    val missing: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "search_name") val searchName: String = SearchText.normalize(name),
    /** Where it was saved, to be shown. [uri] is what opens it. */
    val folder: String? = null,
    /** Why it is not in the folder the user picked. */
    @ColumnInfo(name = "folder_problem") val folderProblem: FolderProblem? = null,
    /** What it was made from. Null for a download. Kept here, because the job can be cleared from the history. */
    @ColumnInfo(name = "source_format") val sourceFormat: FileFormat? = null,
    /** What is not as it was asked for. */
    val note: ResultNote? = null
)

/** What this phone can encode. A cache, rebuilt when [systemBuild] is no longer the running system. */
@Entity(tableName = "encoder_capability")
data class EncoderCapabilityEntity(
    @PrimaryKey val codec: String,
    /** JSON with its own version number, written and read by the engine. */
    val limits: String,
    @ColumnInfo(name = "system_build") val systemBuild: String
)

/** A job and its files as they were at one moment. */
data class JobWithOutputs(
    @Embedded val job: JobEntity,
    @Relation(parentColumns = ["id"], entityColumns = ["job_id"]) val outputs: List<OutputEntity>
)
