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

    /**
     * For the job system only, after its transition function has allowed the change.
     *
     * Does nothing and returns 0 when the job is no longer in [from], so two workers cannot both take it.
     */
    @Query("UPDATE job SET state = :to, error_code = :error WHERE id = :id AND state = :from")
    suspend fun changeState(id: String, from: JobState, to: JobState, error: ErrorCode? = null): Int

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
