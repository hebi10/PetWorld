package com.haebi.petworld.data

import androidx.room.withTransaction
import com.haebi.petworld.data.backup.PetWorldMutationGate
import com.haebi.petworld.data.room.*
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

internal data class HealthChange(
    val row: HealthEntryEntity,
    val original: HealthEntryEntity? = null,
)

internal data class HealthState(
    val petId: String,
    val entries: List<HealthEntryEntity> = emptyList(),
    val failed: Boolean = false,
    val ready: Boolean = false,
) {
    val growth get() = entries.firstOrNull { it.kind == "GROWTH" }
}

internal fun validateHealthData(pets: List<PetEntity>, rows: List<HealthEntryEntity>) {
    val owners = pets.mapTo(hashSetOf()) { it.id }
    val ids = hashSetOf<String>()
    for (row in rows) {
        require(ids.add(row.id) && row.id.isNotBlank() && row.id.length <= 160 && row.petId in owners)
        require(row.title.isNotBlank() && row.title.length <= 80 && row.detail.length <= 32_768)
        require(LocalDate.parse(row.date).year in 1900..9999)
        require(row.photoFile == null || Regex("pet_[a-z0-9-]+[.]jpg").matches(row.photoFile))
        when (row.kind) {
            "GROWTH" -> validateGrowth(row)
            else -> error("지원하지 않는 건강 기록입니다.")
        }
    }
}

internal class HealthRepository(private val db: PetWorldDatabase) {
    suspend fun save(change: HealthChange) = PetWorldMutationGate.mutex.withLock {
        db.withTransaction {
            val row = change.row
            val pet = db.petDao().find(row.petId)?.takeUnless { it.isArchived }
                ?: error("활성 프로필을 확인해 주세요.")
            val original = db.healthDao().find(row.id)
            check(original == change.original && (original == null ||
                (row.petId == original.petId && row.kind == original.kind))) {
                "이미 변경된 기록입니다. 다시 열어 주세요."
            }
            validateHealthData(listOf(pet), listOf(row))
            db.healthDao().put(row)
        }
    }
}
