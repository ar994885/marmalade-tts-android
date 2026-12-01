package app.marmalade.tts.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Room DAO for [VoiceBlend] rows.
 *
 * [getAll] is the single source the app's startup collector watches: it pushes
 * every row into [app.marmalade.tts.data.KokoroDirectVoiceCatalog]'s user-blend
 * registry and mirrors them into `voice_meta` for the picker, so creating,
 * editing or deleting a blend needs no other write path.
 *
 * There are no built-ins in this table — the five presets live in the catalog
 * code — so nothing here needs the `isBuiltin` guards [EffectDao] carries.
 */
@Dao
interface VoiceBlendDao {

    @Query("SELECT * FROM voice_blend ORDER BY sortOrder, createdAt")
    fun getAll(): Flow<List<VoiceBlend>>

    @Query("SELECT * FROM voice_blend ORDER BY sortOrder, createdAt")
    suspend fun getAllOnce(): List<VoiceBlend>

    @Query("SELECT * FROM voice_blend WHERE voiceKey = :voiceKey LIMIT 1")
    suspend fun findById(voiceKey: String): VoiceBlend?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(blend: VoiceBlend)

    @Query("DELETE FROM voice_blend WHERE voiceKey = :voiceKey")
    suspend fun deleteById(voiceKey: String)
}
