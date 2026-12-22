package com.ta7weel.core.database

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import com.ta7weel.core.model.ErrorCode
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

    @Query("UPDATE job SET any_network = 1 WHERE id = :id")
    suspend fun allowAnyNetwork(id: String)

    /** Files made by the job stay in the library. */
    @Query("DELETE FROM job WHERE id = :id")
    suspend fun delete(id: String)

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

    @Query("SELECT * FROM job_progress WHERE job_id = :jobId")
    fun observeProgress(jobId: String): Flow<JobProgressEntity?>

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

@Dao
interface OutputDao {
    @Insert
    suspend fun insert(output: OutputEntity)

    @Query("SELECT * FROM output ORDER BY created_at DESC, id")
    fun observeAll(): Flow<List<OutputEntity>>

    @Query("SELECT * FROM output WHERE job_id = :jobId ORDER BY created_at, id")
    suspend fun findFor(jobId: String): List<OutputEntity>

    /** Finds files by name. [text] must come from [SearchText.normalize]. */
    @Query("SELECT * FROM output WHERE instr(search_name, :text) > 0 ORDER BY created_at DESC, id")
    fun observeMatching(text: String): Flow<List<OutputEntity>>

    @Query("UPDATE output SET missing = :missing WHERE id = :id")
    suspend fun setMissing(id: String, missing: Boolean)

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
