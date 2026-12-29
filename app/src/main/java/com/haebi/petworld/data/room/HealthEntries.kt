package com.haebi.petworld.data.room

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** One entry per event. Dates are local calendar dates, never inferred medical deadlines. */
@Entity(
    tableName = "health_entries",
    foreignKeys = [ForeignKey(entity = PetEntity::class, parentColumns = ["id"],
        childColumns = ["petId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["petId", "date"])],
)
data class HealthEntryEntity(
    @PrimaryKey val id: String,
    val petId: String,
    val kind: String,
    val date: String,
    val title: String,
    val detail: String,
    val photoFile: String? = null,
)

@Dao
interface HealthDao {
    @Query("SELECT petId AS pet_id, COUNT(*) AS record_count FROM health_entries GROUP BY petId")
    fun watchCounts(): Flow<List<CarePetCount>>
    @Query("SELECT * FROM health_entries WHERE petId = :petId ORDER BY date DESC, id")
    fun watch(petId: String): Flow<List<HealthEntryEntity>>
    @Query("SELECT * FROM health_entries WHERE id = :id")
    suspend fun find(id: String): HealthEntryEntity?
    @Query("SELECT * FROM health_entries WHERE petId = :petId")
    suspend fun forPet(petId: String): List<HealthEntryEntity>
    @Query("SELECT * FROM health_entries ORDER BY petId, date, id")
    suspend fun listAll(): List<HealthEntryEntity>
    @Insert suspend fun insertAll(rows: List<HealthEntryEntity>)
    @Upsert suspend fun put(row: HealthEntryEntity)
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE health_entries (
            id TEXT NOT NULL PRIMARY KEY, petId TEXT NOT NULL, kind TEXT NOT NULL,
            date TEXT NOT NULL, title TEXT NOT NULL, detail TEXT NOT NULL, photoFile TEXT,
            FOREIGN KEY(petId) REFERENCES pets(id) ON DELETE CASCADE
        )""")
        db.execSQL("CREATE INDEX index_health_entries_petId_date ON health_entries(petId, date)")
    }
}
