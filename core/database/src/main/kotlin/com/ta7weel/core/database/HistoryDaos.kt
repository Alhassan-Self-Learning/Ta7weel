package com.ta7weel.core.database

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import com.ta7weel.core.model.ErrorCode
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.model.JobState
import com.ta7weel.core.model.SearchText
import kotlinx.coroutines.flow.Flow

@Dao
interface JobDao {
    @Insert
    suspend fun insert(batch: BatchEntity)

    @Insert
    suspend fun insert(jobs: List<JobEntity>)

    @Query("SELECT * FROM job WHERE id = :id")
    suspend fun find(id: String): JobEntity?

    @Query("SELECT * FROM job ORDER BY created_at DESC, id")
    fun observeAll(): Flow<List<JobEntity>>

    /** Reads both tables together. Two separate reads can show a finished job whose file is not there yet. */
    @Transaction
    @Query("SELECT * FROM job ORDER BY created_at DESC, id")
    fun observeAllWithOutputs(): Flow<List<JobWithOutputs>>

    /** Everything that has not ended, the most urgent first. */
    @Query(
        """
        SELECT * FROM job WHERE state NOT IN ('Done', 'Failed', 'Cancelled')
        ORDER BY priority DESC, created_at, id
        """
    )
    suspend fun findUnfinished(): List<JobEntity>

    /** Emits after any change to a job, but not for progress. */
    @Query("SELECT COUNT(*) FROM job WHERE state NOT IN ('Done', 'Failed', 'Cancelled')")
    fun observeUnfinishedCount(): Flow<Int>

    @Query("SELECT * FROM job WHERE batch_id = :batchId ORDER BY created_at, id")
    suspend fun findInBatch(batchId: String): List<JobEntity>

    /** The conversion that waits for the file of this download. */
    @Query("SELECT * FROM job WHERE follows = :downloadId LIMIT 1")
    suspend fun findFollower(downloadId: String): JobEntity?

    /**
     * What there is to do, in order. A conversion whose download is not done is not among it. One question and not
     * two, because jobs that are added in between would look as if they waited for nothing.
     */
    @Query(
        """
        SELECT * FROM job WHERE kind = :kind AND state NOT IN ('Done', 'Failed', 'Cancelled') AND NOT EXISTS (
            SELECT 1 FROM job AS download WHERE download.id = job.follows AND download.state != 'Done'
        )
        ORDER BY priority DESC, created_at, id
        """
    )
    suspend fun findReady(kind: JobKind): List<JobEntity>

    @Query("SELECT * FROM batch WHERE id = :id")
    suspend fun findBatch(id: String): BatchEntity?

    /**
     * For the job system only, after its transition function has allowed the change.
     *
     * Does nothing and returns 0 when the job is no longer in [from], so two workers cannot both take it.
     * [attempt], [interruptions] and [startedAt] keep their value when they are null.
     */
    @Query(
        """
        UPDATE job SET state = :to, error_code = :error, retry_at = :retryAt, finished_at = :finishedAt,
            started_at = COALESCE(:startedAt, started_at), attempt = COALESCE(:attempt, attempt),
            interruptions = COALESCE(:interruptions, interruptions)
        WHERE id = :id AND state = :from
        """
    )
    suspend fun changeState(
        id: String,
        from: JobState,
        to: JobState,
        error: ErrorCode? = null,
        retryAt: Long? = null,
        attempt: Int? = null,
        interruptions: Int? = null,
        startedAt: Long? = null,
        finishedAt: Long? = null
    ): Int

    @Query("UPDATE job SET interruptions = 0 WHERE id = :id AND interruptions > 0")
    suspend fun forgetInterruptions(id: String)

    @Query("UPDATE job SET any_network = 1 WHERE id = :id")
    suspend fun allowAnyNetwork(id: String)

    /** What a download turned out to be. Values that are null stay as they are. */
    @Query(
        """
        UPDATE job SET input_name = COALESCE(:name, input_name), search_name = COALESCE(:searchName, search_name),
            input_size = COALESCE(:size, input_size), target_format = COALESCE(:format, target_format)
        WHERE id = :id
        """
    )
    suspend fun describe(
        id: String,
        name: String?,
        size: Long?,
        format: FileFormat?,
        searchName: String? = name?.let(SearchText::normalize)
    )

    /** Tells a conversion what its download brought. */
    @Query(
        """
        UPDATE job SET input_name = :name, search_name = :searchName, input_size = :size, source_format = :format
        WHERE id = :id
        """
    )
    suspend fun setInput(
        id: String,
        name: String,
        size: Long,
        format: FileFormat,
        searchName: String = SearchText.normalize(name)
    )

    @Query("UPDATE job SET input_uri = :uri WHERE id = :id")
    suspend fun setInputUri(id: String, uri: String)

    /** Puts jobs that ended back as if they had just been added. Files they made stay in the library. */
    @Transaction
    suspend fun replace(jobs: List<JobEntity>) {
        jobs.forEach { delete(it.id) }
        insert(jobs)
    }

    @Query("UPDATE job SET restarted = :restarted WHERE id = :id")
    suspend fun setRestarted(id: String, restarted: Boolean)

    /** Removes the links of jobs that ended before these times. The entries stay. */
    @Query(
        """
        UPDATE job SET source_link = NULL WHERE source_link IS NOT NULL AND (
            (state = 'Done' AND finished_at <= :doneBefore) OR
            (state IN ('Failed', 'Cancelled') AND finished_at <= :otherBefore)
        )
        """
    )
    suspend fun forgetLinks(doneBefore: Long, otherBefore: Long)

    /** Private jobs that are done or cancelled, and failed ones that nobody has started again in time. */
    @Query(
        """
        SELECT * FROM job WHERE is_private = 1 AND
            (state IN ('Done', 'Cancelled') OR (state = 'Failed' AND finished_at <= :failedBefore))
        """
    )
    suspend fun findEndedPrivate(failedBefore: Long): List<JobEntity>

    /** Leaves no trace of a job here. The files it saved are not touched. */
    @Transaction
    suspend fun erase(job: JobEntity) {
        deleteOutputsOf(job.id)
        delete(job.id)
        job.batchId?.let { deleteEmptyBatch(it) }
    }

    @Query("DELETE FROM output WHERE job_id = :jobId")
    suspend fun deleteOutputsOf(jobId: String)

    @Query("DELETE FROM batch WHERE id = :id AND NOT EXISTS (SELECT 1 FROM job WHERE batch_id = :id)")
    suspend fun deleteEmptyBatch(id: String)

    /** Files made by the job stay in the library. */
    @Query("DELETE FROM job WHERE id = :id")
    suspend fun delete(id: String)

    /**
     * Clears the history up to a time. Files stay in the library and on the phone. The two halves of a linked job
     * go together, so one of them never stays alone.
     */
    @Transaction
    suspend fun clearEnded(endedBefore: Long) {
        deleteEnded(endedBefore)
        deleteEmptyBatches()
    }

    @Query(
        """
        DELETE FROM job WHERE state IN ('Done', 'Failed', 'Cancelled') AND finished_at <= :endedBefore
            AND id NOT IN (
                SELECT other.follows FROM job AS other WHERE other.follows IS NOT NULL
                    AND (other.state NOT IN ('Done', 'Failed', 'Cancelled') OR other.finished_at > :endedBefore)
            )
            AND (follows IS NULL OR follows NOT IN (
                SELECT other.id FROM job AS other
                WHERE other.state NOT IN ('Done', 'Failed', 'Cancelled') OR other.finished_at > :endedBefore
            ))
        """
    )
    suspend fun deleteEnded(endedBefore: Long)

    /**
     * Removes these jobs from the history, unless they run again by now. Files stay in the library and on the phone.
     * Each id can be either half of a linked job, and always takes the other half with it.
     */
    @Transaction
    suspend fun deleteEnded(ids: Collection<String>) {
        ids.forEach { id -> find(id)?.let { deleteWhole(it.follows ?: it.id) } }
        deleteEmptyBatches()
    }

    /** [first] is the download of a linked job, or a job that is alone. */
    @Query(
        """
        DELETE FROM job WHERE (id = :first OR follows = :first) AND NOT EXISTS (
            SELECT 1 FROM job AS half WHERE (half.id = :first OR half.follows = :first)
                AND half.state NOT IN ('Done', 'Failed', 'Cancelled')
        )
        """
    )
    suspend fun deleteWhole(first: String)

    @Query("DELETE FROM batch WHERE id NOT IN (SELECT batch_id FROM job WHERE batch_id IS NOT NULL)")
    suspend fun deleteEmptyBatches()

    /** Finds jobs by file name or batch title. [text] must come from [SearchText.normalize]. */
    @Query(
        """
        SELECT job.* FROM job LEFT JOIN batch ON batch.id = job.batch_id
        WHERE instr(job.search_name, :text) > 0 OR instr(batch.search_title, :text) > 0
        ORDER BY job.created_at DESC, job.id
        """
    )
    fun observeMatching(text: String): Flow<List<JobEntity>>

    @Upsert
    suspend fun saveProgress(progress: JobProgressEntity)

    @Query("SELECT * FROM job_progress")
    fun observeAllProgress(): Flow<List<JobProgressEntity>>

    @Query("SELECT * FROM job_progress WHERE job_id = :jobId")
    suspend fun findProgress(jobId: String): JobProgressEntity?

    @Query("DELETE FROM job_progress WHERE job_id = :jobId")
    suspend fun deleteProgress(jobId: String)

    @Upsert
    suspend fun saveTransfer(transfer: TransferEntity)

    @Query("SELECT * FROM transfer WHERE job_id = :jobId")
    suspend fun findTransfer(jobId: String): TransferEntity?

    @Query("DELETE FROM transfer WHERE job_id = :jobId")
    suspend fun deleteTransfer(jobId: String)
}

/** How much the library holds. */
data class LibraryTotals(val files: Int, val bytes: Long)

/** Only what it takes to look for a file. Reading all of a large library takes long. */
data class SavedPlace(val id: String, val uri: String, val missing: Boolean)

@Dao
interface OutputDao {
    @Insert
    suspend fun insert(output: OutputEntity)

    @Insert
    suspend fun insertAll(outputs: List<OutputEntity>)

    @Query("SELECT * FROM output ORDER BY created_at DESC, id")
    fun observeAll(): Flow<List<OutputEntity>>

    /** The start of [observeAll], for a large library. */
    @Query("SELECT * FROM output ORDER BY created_at DESC, id LIMIT :count")
    suspend fun findNewest(count: Int): List<OutputEntity>

    @Query("SELECT * FROM output WHERE job_id = :jobId ORDER BY created_at, id")
    suspend fun findFor(jobId: String): List<OutputEntity>

    /** Finds files by name. [text] must come from [SearchText.normalize]. */
    @Query("SELECT * FROM output WHERE instr(search_name, :text) > 0 ORDER BY created_at DESC, id")
    fun observeMatching(text: String): Flow<List<OutputEntity>>

    @Query("SELECT COUNT(*) AS files, TOTAL(size) AS bytes FROM output WHERE missing = 0")
    fun observeTotals(): Flow<LibraryTotals>

    @Query("SELECT id, uri, missing FROM output")
    suspend fun findPlaces(): List<SavedPlace>

    /** Null when it is not in the library any more. */
    @Query("SELECT * FROM output WHERE id = :id")
    fun observe(id: String): Flow<OutputEntity?>

    @Query("UPDATE output SET missing = :missing WHERE id = :id")
    suspend fun setMissing(id: String, missing: Boolean)

    /** One change for all of them, so that a large library is not shown again for every file. */
    @Transaction
    suspend fun setMissing(changes: Map<String, Boolean>) = changes.forEach { (id, missing) -> setMissing(id, missing) }

    /** After the file got another name or place. */
    @Query(
        """
        UPDATE output SET uri = :uri, name = :name, search_name = :searchName, folder = :folder,
            folder_problem = NULL, missing = 0
        WHERE id = :id
        """
    )
    suspend fun setPlace(
        id: String,
        uri: String,
        name: String,
        folder: String?,
        searchName: String = SearchText.normalize(name)
    )

    @Transaction
    suspend fun deleteAll(ids: List<String>) = ids.forEach { delete(it) }

    /** Removes the entry from the library. The file itself is not touched. */
    @Query("DELETE FROM output WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface EncoderCapabilityDao {
    /** Empty after a system update, which means the phone has to be checked again. */
    @Query("SELECT * FROM encoder_capability WHERE system_build = :systemBuild ORDER BY codec")
    suspend fun findFor(systemBuild: String): List<EncoderCapabilityEntity>

    @Transaction
    suspend fun replaceAll(capabilities: List<EncoderCapabilityEntity>) {
        deleteAll()
        insert(capabilities)
    }

    @Insert
    suspend fun insert(capabilities: List<EncoderCapabilityEntity>)

    @Query("DELETE FROM encoder_capability")
    suspend fun deleteAll()
}
