package com.haebi.petworld.data.room

import androidx.room.*
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

// A zero mask means once. Monday is bit 0. Null zone means the current device zone.
@Entity(tableName = "routines", indices = [Index("petId")], foreignKeys = [
    ForeignKey(entity = PetEntity::class, parentColumns = ["id"], childColumns = ["petId"], onDelete = ForeignKey.CASCADE)
])
data class RoutineEntity(
    @PrimaryKey val id: String,
    val petId: String,
    val title: String,
    val startDate: String,
    val time: String,
    val weekdays: Int = 0,
    val zoneId: String? = null,
    val paused: Boolean = false,
    val notify: Boolean = false,
    val confirmed: Boolean = false,
    val source: String? = null,
)

// A snapshot survives schedule changes. Snoozing never changes the original key.
@Entity(tableName = "occurrences", primaryKeys = ["petId", "routineId", "scheduledAt"], foreignKeys = [
    ForeignKey(entity = PetEntity::class, parentColumns = ["id"], childColumns = ["petId"], onDelete = ForeignKey.CASCADE)
])
data class OccurrenceEntity(
    val petId: String,
    val routineId: String,
    val scheduledAt: String,
    val status: String,
    val title: String,
    val note: String = "",
    val snoozeUntil: Long? = null,
    val notifiedAt: Long? = null,
)

@Entity(tableName = "hidden_suggestions", primaryKeys = ["petId", "source"], foreignKeys = [
    ForeignKey(entity = PetEntity::class, parentColumns = ["id"], childColumns = ["petId"], onDelete = ForeignKey.CASCADE)
])
data class HiddenSuggestionEntity(val petId: String, val source: String)

@Dao
interface RoutineDao {
    @Query("""SELECT c.* FROM care_entries c JOIN pets p ON p.id = c.pet_id
        WHERE p.is_archived = 0 ORDER BY c.occurred_at DESC, c.created_at DESC, c.id DESC LIMIT 5""")
    fun watchRecent(): Flow<List<CareEntity>>
    @Query("SELECT * FROM routines") fun watchRoutines(): Flow<List<RoutineEntity>>
    @Query("SELECT * FROM occurrences ORDER BY scheduledAt DESC") fun watchOccurrences(): Flow<List<OccurrenceEntity>>
    @Query("SELECT * FROM hidden_suggestions") fun watchHidden(): Flow<List<HiddenSuggestionEntity>>
    @Query("SELECT * FROM routines") suspend fun routines(): List<RoutineEntity>
    @Query("SELECT * FROM occurrences") suspend fun occurrences(): List<OccurrenceEntity>
    @Query("SELECT * FROM hidden_suggestions") suspend fun hidden(): List<HiddenSuggestionEntity>
    @Insert suspend fun insertRoutines(rows: List<RoutineEntity>)
    @Insert suspend fun insertOccurrences(rows: List<OccurrenceEntity>)
    @Insert suspend fun insertHidden(rows: List<HiddenSuggestionEntity>)
    @Upsert suspend fun putRoutine(entity: RoutineEntity)
    @Upsert suspend fun putOccurrence(entity: OccurrenceEntity)
    @Upsert suspend fun hide(entity: HiddenSuggestionEntity)
    @Query("DELETE FROM hidden_suggestions WHERE petId = :petId")
    suspend fun reveal(petId: String)
    @Query("UPDATE routines SET confirmed = 0 WHERE petId = :petId")
    suspend fun disarm(petId: String)
    @Query("UPDATE routines SET paused = 1, confirmed = 0 WHERE petId = :petId AND source IS NOT NULL AND source != 'vaccine' AND id NOT LIKE 'health:%'")
    suspend fun pauseSuggestions(petId: String)
}

internal fun createRoutineTables(db: SupportSQLiteDatabase) {
    val petKey = "FOREIGN KEY(petId) REFERENCES pets(id) ON UPDATE NO ACTION ON DELETE CASCADE"
    db.execSQL("""CREATE TABLE routines (
        id TEXT NOT NULL PRIMARY KEY, petId TEXT NOT NULL, title TEXT NOT NULL,
        startDate TEXT NOT NULL, time TEXT NOT NULL, weekdays INTEGER NOT NULL,
        zoneId TEXT, paused INTEGER NOT NULL, notify INTEGER NOT NULL,
        confirmed INTEGER NOT NULL, source TEXT, $petKey)""")
    db.execSQL("CREATE INDEX index_routines_petId ON routines(petId)")
    db.execSQL("""CREATE TABLE occurrences (
        petId TEXT NOT NULL, routineId TEXT NOT NULL, scheduledAt TEXT NOT NULL,
        status TEXT NOT NULL, title TEXT NOT NULL, note TEXT NOT NULL,
        snoozeUntil INTEGER, notifiedAt INTEGER,
        PRIMARY KEY(petId, routineId, scheduledAt), $petKey)""")
    db.execSQL("""CREATE TABLE hidden_suggestions (
        petId TEXT NOT NULL, source TEXT NOT NULL, PRIMARY KEY(petId, source), $petKey)""")
}
