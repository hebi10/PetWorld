package com.haebi.petworld.data.room

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.haebi.petworld.data.AdoptionChecklist
import com.haebi.petworld.data.BirthMode
import com.haebi.petworld.data.CareDraft
import com.haebi.petworld.data.CareRepository
import com.haebi.petworld.data.CareType
import com.haebi.petworld.data.PetPhotoStore
import com.haebi.petworld.data.NeuterStatus
import com.haebi.petworld.data.PetDraft
import com.haebi.petworld.data.PetRepository
import com.haebi.petworld.data.PetSex
import com.haebi.petworld.data.PetSpecies
import com.haebi.petworld.data.displayValue
import com.haebi.petworld.data.summarizeCare
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CareRepositoryIntegrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: PetWorldDatabase
    private lateinit var care: CareRepository

    @Before fun setup() = runBlocking {
        database = Room.inMemoryDatabaseBuilder(context, PetWorldDatabase::class.java).build()
        database.petDao().insert(
            PetEntity(
                "cat-a", "나비", "CAT", "", null, null, "UNKNOWN", "UNKNOWN",
                "", null, false, 1L, 1L,
            )
        )
        database.petDao().insert(
            PetEntity(
                "dog-b", "초코", "DOG", "", null, null, "UNKNOWN", "UNKNOWN",
                "", null, false, 2L, 2L,
            )
        )
        care = CareRepository(context, database)
    }

    @After fun teardown() { database.close() }

    private fun water(petId: String, amount: String = "200") = CareDraft(
        petId = petId,
        type = CareType.WATER,
        occurredAt = 1_700_000_000_000L,
        timezoneId = "Asia/Seoul",
        amount = amount,
    )

    @Test fun createEditDeleteAreScopedToOriginalPet() = runBlocking {
        val first = care.save(water("cat-a"))
        val second = care.save(water("dog-b", "120"))
        assertEquals(1, database.careDao().countForPet("cat-a"))
        assertEquals(1, database.careDao().countForPet("dog-b"))
        assertEquals(2, care.observeAll().first().size)
        assertEquals("200mL", first.displayValue())

        val changed = care.save(water("cat-a", "250").copy(id = first.id))
        assertEquals(first.id, changed.id)
        assertEquals(first.createdAt, changed.createdAt)
        assertEquals(250L, database.careDao().find(first.id)?.waterMl)

        val crossPet = runCatching {
            care.save(water("dog-b", "500").copy(id = first.id))
        }
        assertTrue(crossPet.isFailure)
        assertEquals(250L, database.careDao().find(first.id)?.waterMl)
        assertEquals(120L, database.careDao().find(second.id)?.waterMl)

        care.delete(first.id, "cat-a")
        assertEquals(0, database.careDao().countForPet("cat-a"))
        assertEquals(1, database.careDao().countForPet("dog-b"))
        assertEquals("기록 없음", summarizeCare(CareType.WATER, care.observeAll().first().filter { it.petId == "cat-a" }))
    }

    @Test fun identicalRecordsNeverChangeTheOtherPetOrDeleteItsPhoto() = runBlocking {
        val draft = water("cat-a", "1").copy(type = CareType.ELIMINATION)
        val cat = care.save(draft)
        val dog = care.save(draft.copy(petId = "dog-b"))
        val name = "pet_shared-test.jpg"
        val file = requireNotNull(PetPhotoStore(context).fileFor(name))
        val bytes = byteArrayOf(10, 20, 30)
        file.writeBytes(bytes)
        try {
            // Restored data can refer to one archived photo from several rows.
            val dao = database.careDao()
            dao.update(cat.copy(photoFile = name))
            val storedDog = dog.copy(photoFile = name)
            dao.update(storedDog)
            assertEquals(listOf(storedDog), care.observePet("dog-b").first())
            assertEquals(null, care.observeRecord("dog-b", cat.id).first())
            assertTrue(runCatching { care.delete(cat.id, "dog-b") }.isFailure)
            care.save(draft.copy(id = cat.id, note = "수정", removePhoto = true))
            assertTrue(file.isFile && file.readBytes().contentEquals(bytes))
            care.delete(cat.id, "cat-a")
            assertEquals(storedDog, dao.find(dog.id))
            assertTrue(file.isFile)
            care.delete(dog.id, "dog-b")
            assertTrue(!file.exists())
        } finally {
            file.delete()
        }
    }

    @Test fun deletingProfileKeepsAnotherPetsAttachmentUntilLastReferenceIsRemoved() = runBlocking {
        val dao = database.petDao()
        val name = "pet_shared-profile.jpg"
        val file = requireNotNull(PetPhotoStore(context).fileFor(name))
        file.writeBytes(byteArrayOf(4, 5, 6))
        try {
            dao.update(requireNotNull(dao.find("cat-a")).copy(photoFile = name))
            val entry = care.save(water("dog-b", "1").copy(type = CareType.ELIMINATION))
            database.careDao().update(entry.copy(photoFile = name))
            PetRepository(context, database).deleteForever("cat-a")
            assertTrue(file.isFile)
            assertEquals(name, database.careDao().find(entry.id)?.photoFile)
            care.delete(entry.id, "dog-b")
            assertTrue(!file.exists())
        } finally {
            file.delete()
        }
    }

    @Test fun scopedFeedAndAggregatedCountsPreserveAllPets() = runBlocking {
        val a = care.save(water("cat-a"))
        val b = care.save(water("dog-b"))
        val newer = care.save(water("cat-a").copy(occurredAt = 1_700_000_001_000L))
        assertEquals(listOf(newer.id, a.id), care.observePet("cat-a").first().map { it.id })
        assertEquals(listOf(b.id), care.observePet("dog-b").first().map { it.id })
        assertEquals(emptyList<String>(), care.observePet("missing").first().map { it.id })
        assertEquals(mapOf("cat-a" to 2, "dog-b" to 1), care.observeRecordCounts().first())
        care.delete(a.id, "cat-a")
        assertEquals(mapOf("cat-a" to 1, "dog-b" to 1), care.observeRecordCounts().first())
    }

    @Test fun adoptionChecklistStaysWithItsPetThroughProfileEditAndReload() = runBlocking {
        val pets = PetRepository(context, database)
        val checklist = AdoptionChecklist(
            vaccinationHistoryChecked = true,
            nextVaccinationDate = LocalDate.of(2027, 1, 10),
            firstCheckupBooked = true,
            clinicName = "동물병원",
            clinicPhone = "02-123-4567",
        )
        pets.saveAdoptionChecklist("cat-a", checklist)
        val renamed = pets.save(PetDraft(
            id = "cat-a",
            name = "새 이름",
            species = PetSpecies.CAT,
            breed = "",
            birthMode = BirthMode.UNKNOWN,
            birthday = null,
            estimatedAgeYears = "",
            sex = PetSex.UNKNOWN,
            neuterStatus = NeuterStatus.UNKNOWN,
            notes = "",
        ))
        assertEquals(checklist, renamed.adoptionChecklist)

        val reloaded = PetRepository(context, database)
        reloaded.refresh()
        assertEquals(
            mapOf("cat-a" to checklist, "dog-b" to AdoptionChecklist()),
            reloaded.profiles.value.associate { it.id to it.adoptionChecklist },
        )
    }

    @Test fun deleteOnlyWithMatchingPetIdAndArchivedPetCannotRecord() = runBlocking {
        val entry = care.save(water("cat-a"))
        assertTrue(runCatching { care.delete(entry.id, "dog-b") }.isFailure)
        assertNotNull(database.careDao().find(entry.id))
        val cat = database.petDao().find("cat-a")!!
        database.petDao().update(cat.copy(isArchived = true))
        assertTrue(runCatching { care.save(water("cat-a", "300")) }.isFailure)
        assertEquals(1, database.careDao().countForPet("cat-a"))
    }
}
