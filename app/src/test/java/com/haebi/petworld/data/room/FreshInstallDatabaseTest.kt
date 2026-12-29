package com.haebi.petworld.data.room

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// Use a separate Robolectric sandbox for the production database singleton.
@Config(sdk = [35], instrumentedPackages = ["com.haebi.petworld.data.room"])
class FreshInstallDatabaseTest {
    @Test fun openingFreshDatabaseDoesNotPopulateProfilesOrCareRecords() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = PetWorldDatabase.get(context)
        try {
            assertTrue("A new install must have no pet profiles", database.petDao().list().isEmpty())
            assertTrue("A new install must have no care records", database.careDao().listAll().isEmpty())
            assertTrue(database.healthDao().listAll().isEmpty())
            assertTrue("No photo may be referenced", database.careDao().referencedPhotoNames().isEmpty())
            assertTrue("No schedule or reminder may be created", database.routineDao().routines().isEmpty())
            assertTrue("No completed tasks may be created", database.routineDao().occurrences().isEmpty())
            assertTrue("No suggestion may start hidden", database.routineDao().hidden().isEmpty())
        } finally {
            database.close()
        }
    }
}
