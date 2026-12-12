package com.syncrow.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.syncrow.data.db.CloudTrainingPlan
import com.syncrow.data.db.SyncRowDatabase
import com.syncrow.data.db.TrainingBlock
import com.syncrow.data.db.TrainingBlockWithSegments
import com.syncrow.data.db.TrainingPlan
import com.syncrow.data.db.TrainingSegment
import com.syncrow.data.db.User
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TrainingArchiveTest {
  private lateinit var db: SyncRowDatabase

  @Before
  fun setup() {
    db =
      Room.inMemoryDatabaseBuilder(
          ApplicationProvider.getApplicationContext(),
          SyncRowDatabase::class.java
        )
        .allowMainThreadQueries()
        .build()
  }

  @After
  fun close() {
    db.close()
  }

  private fun cloud(watts: Int = 100): CloudTrainingPlan =
    CloudTrainingPlan(
      globalId = "cloud-id",
      name = "Plan",
      description = "Original",
      difficulty = "Beginner",
      intensity = "Easy",
      isFavorite = false,
      activityType = "ROWING",
      createdAt = 42,
      lastUpdated = 50,
      blocks =
        listOf(
          TrainingBlockWithSegments(
            TrainingBlock(planId = 0, orderIndex = 0, name = "Block", repeatCount = 2),
            listOf(
              TrainingSegment(
                blockId = 0,
                orderIndex = 0,
                segmentType = "ACTIVE",
                durationType = "TIME",
                durationValue = 30,
                targetWatts = watts
              )
            )
          )
        )
    )

  @Test
  fun archivedPlanDoesNotReappearAndCanBeRestored() = runBlocking {
    val dao = db.trainingDao()
    dao.restoreCloudPlan(cloud(), "owner", false)
    val original = dao.getAllPlansWithDetails().first().single()

    assertTrue(dao.archiveAndDeletePlan(original.plan.id, "owner"))
    assertTrue(dao.getAllTrainingPlans().first().isEmpty())
    val archive = dao.getArchivedPlans().first().single()

    repeat(2) { dao.restoreCloudPlan(cloud(), "owner", false) }
    assertTrue(dao.getAllTrainingPlans().first().isEmpty())
    assertTrue(dao.restoreArchivedPlan(archive.id))
    val restored = dao.getAllPlansWithDetails().first().single()
    assertEquals(original.plan.globalId, restored.plan.globalId)
    assertEquals(original.plan.createdAt, restored.plan.createdAt)
    assertEquals(original.plan.lastUpdated, restored.plan.lastUpdated)
    assertEquals(2, restored.blocks.single().block.repeatCount)
    assertEquals(100, restored.blocks.single().segments.single().targetWatts)
    assertTrue(dao.getArchivedPlans().first().isEmpty())
  }

  @Test
  fun changedCloudContentIsArchivedAndOtherAccountsAreNotSuppressed() = runBlocking {
    val dao = db.trainingDao()
    dao.restoreCloudPlan(cloud(), "owner", false)
    val original = dao.getAllTrainingPlans().first().single()
    assertTrue(dao.archiveAndDeletePlan(original.id, "owner"))
    val archive = dao.getArchivedPlans().first().single()

    dao.restoreCloudPlan(cloud(watts = 101), "owner", false)
    assertTrue(dao.getAllPlansWithDetails().first().isEmpty())
    val changedArchive = dao.getArchivedPlans().first().single { it.id != archive.id }
    dao.restoreCloudPlan(cloud(watts = 101), "owner", false)
    assertEquals(2, dao.getArchivedPlans().first().size)
    assertTrue(dao.restoreArchivedPlan(archive.id))
    assertTrue(dao.restoreArchivedPlan(changedArchive.id))
    val plans = dao.getAllPlansWithDetails().first()
    assertEquals(2, plans.size)
    assertEquals(
      setOf(100, 101),
      plans.map { it.blocks.single().segments.single().targetWatts }.toSet()
    )
    assertNotEquals(plans[0].plan.globalId, plans[1].plan.globalId)

    assertTrue(
      dao.archiveAndDeletePlan(plans.single { it.plan.globalId == "cloud-id" }.plan.id, "owner")
    )
    dao.restoreCloudPlan(cloud(watts = 101), "other-owner", true)
    assertNotNull(dao.getPlanByGlobalId("cloud-id"))
  }

  @Test
  fun migrationPreservesExistingRecords() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    val name = "archive-migration-test.db"
    context.deleteDatabase(name)
    var fileDb = Room.databaseBuilder(context, SyncRowDatabase::class.java, name).build()
    try {
      val userId = fileDb.userDao().insertUser(User(name = "Existing user"))
      val planId =
        fileDb
          .trainingDao()
          .insertTrainingPlan(
            TrainingPlan(
              name = "Existing plan",
              description = "",
              difficulty = "Beginner",
              intensity = "Easy"
            )
          )
      fileDb.close()
      SQLiteDatabase.openDatabase(
          context.getDatabasePath(name).path,
          null,
          SQLiteDatabase.OPEN_READWRITE
        )
        .use {
          it.execSQL("DROP TABLE archived_training_plans")
          it.execSQL("PRAGMA user_version = 15")
        }
      fileDb =
        Room.databaseBuilder(context, SyncRowDatabase::class.java, name)
          .addMigrations(SyncRowDatabase.MIGRATION_15_16)
          .build()
      assertEquals("Existing user", fileDb.userDao().getUserById(userId)?.name)
      assertEquals("Existing plan", fileDb.trainingDao().getPlanByIdSync(planId)?.name)
      assertTrue(fileDb.trainingDao().getArchivedPlans().first().isEmpty())
    } finally {
      fileDb.close()
      context.deleteDatabase(name)
    }
  }
}
