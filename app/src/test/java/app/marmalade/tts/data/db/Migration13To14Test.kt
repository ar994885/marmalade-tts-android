package app.marmalade.tts.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v13 → v14 ([MIGRATION_13_14], the `voice_blend` table) against a real v13
 * database built from the exported `schemas/.../13.json`.
 *
 * The app's builder also arms `fallbackToDestructiveMigration()`, which would
 * hide a broken migration by wiping every alias. This test opens the file with
 * the migration alone, so Room's post-migration schema check (against the v14
 * entities) fails loudly instead.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Migration13To14Test {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dbFile: File get() = context.getDatabasePath(DB_NAME)

    @Before
    fun createV13() {
        dbFile.parentFile?.mkdirs()
        dbFile.delete()
        val schema = JSONObject(File(SCHEMA_13).readText()).getJSONObject("database")
        val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) {
                db.execSQL(
                    indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table),
                )
            }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
        db.execSQL(
            "INSERT INTO voice_alias (id, name, engine, voiceId, speed, effectPreset, createdAt, " +
                "sentencePauseMs) VALUES ('a1', 'narrator', 'kokoro-direct-v1_0', " +
                "'kokoro-direct-v1_0:af_bella', 1.0, 'NONE', 1000, 250)",
        )
        db.execSQL(
            "INSERT INTO voice_meta (id, engine, displayName, languageCode, sampleRate, " +
                "gender, isInstalled, sortOrder) VALUES ('kokoro-direct-v1_0:af_bella', " +
                "'kokoro-direct-v1_0', '🇺🇸 Bella', 'en-US', 24000, 'female', 0, 2)",
        )
        db.version = 13
        db.close()
    }

    @After
    fun tearDown() {
        context.deleteDatabase(DB_NAME)
    }

    private fun openV14(): MarmaladeDb =
        Room.databaseBuilder(context, MarmaladeDb::class.java, DB_NAME)
            .addMigrations(MIGRATION_13_14)
            .allowMainThreadQueries()
            .build()

    /**
     * The upgrade must not disturb anything the user already has: the blend
     * table is additive, so aliases, their pauses and the seeded voice rows all
     * have to come through untouched.
     */
    @Test
    fun `aliases and voice rows survive the upgrade`() = runTest {
        val db = openV14()
        try {
            val alias = db.voiceAliasDao().findById("a1")
            assertNotNull(alias)
            alias!!
            assertEquals("narrator", alias.name)
            assertEquals("kokoro-direct-v1_0:af_bella", alias.voiceId)
            assertEquals(250, alias.sentencePauseMs)
            assertNotNull(db.voiceMetaDao().findById("kokoro-direct-v1_0:af_bella"))
        } finally {
            db.close()
        }
    }

    @Test
    fun `the blend table starts empty and stores a blend`() = runTest {
        val db = openV14()
        try {
            val dao = db.voiceBlendDao()
            assertTrue(dao.getAllOnce().isEmpty())
            assertNull(dao.findById("my_warm"))

            dao.upsert(
                VoiceBlend(
                    voiceKey = "my_warm",
                    name = "Warm Narrator",
                    partsSpec = "af_bella:0.7|af_nicole:0.3",
                    sortOrder = 58,
                    createdAt = 2_000L,
                ),
            )

            val stored = dao.findById("my_warm")
            assertNotNull(stored)
            assertEquals("Warm Narrator", stored!!.name)
            assertEquals("af_bella:0.7|af_nicole:0.3", stored.partsSpec)
            assertEquals(58, stored.sortOrder)
            assertEquals(2_000L, stored.createdAt)

            dao.deleteById("my_warm")
            assertNull(dao.findById("my_warm"))
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB_NAME = "migration-13-14.db"

        /** Unit tests run with the module directory as the working directory. */
        const val SCHEMA_13 = "schemas/app.marmalade.tts.data.db.MarmaladeDb/13.json"
    }
}
