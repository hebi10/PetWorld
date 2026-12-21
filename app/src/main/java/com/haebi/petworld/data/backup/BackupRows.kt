package com.haebi.petworld.data.backup

import androidx.room.withTransaction
import com.haebi.petworld.data.room.CareEntity
import com.haebi.petworld.data.room.HiddenSuggestionEntity
import com.haebi.petworld.data.room.OccurrenceEntity
import com.haebi.petworld.data.room.PetEntity
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.data.room.RoutineEntity

/** Export, import and rollback must always snapshot the same set of Room tables. */
internal data class BackupRows(
    val pets: List<PetEntity>,
    val entries: List<CareEntity>,
    val routines: List<RoutineEntity>,
    val occurrences: List<OccurrenceEntity>,
    val hidden: List<HiddenSuggestionEntity>,
)

internal suspend fun PetWorldDatabase.readBackupRows(): BackupRows = withTransaction {
    BackupRows(
        petDao().list(), careDao().listAll(), routineDao().routines(),
        routineDao().occurrences(), routineDao().hidden(),
    )
}

internal suspend fun PetWorldDatabase.replaceBackupRows(rows: BackupRows) = withTransaction {
    // All child tables use ON DELETE CASCADE. A failed insert rolls the transaction back.
    petDao().deleteAll()
    rows.pets.forEach { petDao().insert(it) }
    careDao().insertAll(rows.entries)
    routineDao().insertRoutines(rows.routines)
    routineDao().insertOccurrences(rows.occurrences)
    routineDao().insertHidden(rows.hidden)
}
