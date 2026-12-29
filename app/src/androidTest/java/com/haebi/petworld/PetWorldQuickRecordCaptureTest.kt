package com.haebi.petworld

import com.haebi.petworld.data.CareDraft
import com.haebi.petworld.data.CareType
import com.haebi.petworld.data.toEntity
import java.time.ZoneId
import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.haebi.petworld.data.ThemePreferences
import com.haebi.petworld.data.room.PetEntity
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PetWorldQuickRecordCaptureTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val database = PetWorldDatabase.get(context)
    private val preferences = ThemePreferences(context)
    private val root = File(context.getExternalFilesDir(null), "ui05-captures")
    private val petId = "ui05-cat"

    @Test fun quickRecordTwoColumnOptionsAndNavigation() {
        root.deleteRecursively()
        check(root.mkdirs())
        try {
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                seed(mode)
                val folder = File(root, mode.name.lowercase()).apply { mkdirs() }
                ActivityScenario.launch(MainActivity::class.java).use {
                    seen("나비의 하루")
                    verifyChosenRoutine(File(root, "care-${mode.name.lowercase()}").apply { mkdirs() })
                    tap("빠른 기록 추가")
                    seen("나비의 기록 추가")
                    listOf("식사", "음수", "배변", "활동", "체중").forEach(::seen)
                    seen("닫기")
                    capture(folder, "S05-quick-record-sheet")

                    tap("식사", description = "식사 기록 추가")
                    seen("나비 · 식사 기록")
                    capture(folder, "S06-food-from-quick")
                    verifyFoodKindRows()
                    tap("닫기")
                    seen("나비의 하루")

                    tap("빠른 기록 추가")
                    tap("체중", description = "체중 기록 추가")
                    seen("나비 · 체중 기록")
                    capture(folder, "S10-weight-from-quick")
                    tap("닫기")
                    seen("나비의 하루")

                    tap("빠른 기록 추가")
                    tap("닫기")
                    seen("빠른 기록 추가")

                    if (mode == ThemeMode.LIGHT) {
                        verifyOptionalStoolCondition()
                        verifySavingOutsideThePreviousTypeFilter()
                        verifyRecentMealOutsideWaterFilter()
                    }
                }
                assertTrue(File(folder, "S05-quick-record-sheet.png").isFile)
                assertTrue(File(folder, "S06-food-from-quick.png").isFile)
                assertTrue(File(folder, "S10-weight-from-quick.png").isFile)
            }
        } finally {
            runBlocking {
                database.petDao().deleteAll()
                preferences.selectPet(null)
                preferences.setThemeMode(ThemeMode.SYSTEM)
            }
        }
    }

    private fun verifyFoodKindRows() {
        val config = context.resources.configuration
        val centers = listOf("사료", "습식", "간식", "기타").map { name ->
            val bounds = device.wait(Until.findObject(By.text(name)), 2_000)?.visibleBounds
            if (bounds == null || bounds.isEmpty) failWithScreen("식사 종류가 보이지 않습니다. $name")
            bounds.centerY()
        }
        // Avoid an orphaned fourth option. Small label baseline differences are fine.
        val tolerance = 8 * context.resources.displayMetrics.density
        fun aligned(first: Int, second: Int) = kotlin.math.abs(centers[first] - centers[second]) <= tolerance
        if (!aligned(0, 1) || !aligned(2, 3)) failWithScreen("식사 종류가 한쪽으로 치우쳤습니다.")
        if (config.screenWidthDp >= 400 && config.fontScale <= 1f && !aligned(0, 3)) {
            failWithScreen("일반 너비에서 식사 종류 4개가 한 행에 있어야 합니다.")
        }
        if ((config.screenWidthDp <= 360 || config.fontScale >= 1.3f) && aligned(0, 3)) {
            failWithScreen("좁은 화면 또는 큰 글자에서는 식사 종류를 두 행으로 나눠야 합니다.")
        }
    }

    private fun verifyChosenRoutine(folder: File) {
        // No notification opt-in. The emulator exercises the real Room and Compose flow.
        tap("일정 관리")
        seen("일정과 알림")
        tap("돌봄 제안 보기")
        seen("화장실 상태 확인")
        capture(folder, "suggestions")
        tap("화장실 상태 확인")
        tap("1개 일정 설정하기")
        seen("일정 만들기")
        tap("매일")
        capture(folder, "editor")
        runBlocking { assertTrue(database.routineDao().routines().isEmpty()) }
        tap("일정 저장")
        seen("일정과 알림")
        seen("알림 끔")
        runBlocking {
            val row = database.routineDao().routines().single()
            assertEquals(petId, row.petId)
            assertEquals(127, row.weekdays)
            assertTrue(!row.notify && !row.confirmed)
            // Keep the fixture on the current day even for tests that run just before midnight.
            if (row.startDate != java.time.LocalDate.now().toString()) {
                database.routineDao().putRoutine(row.copy(startDate = java.time.LocalDate.now().toString()))
            }
        }
        tap("닫기")
        seen("화장실 상태 확인")
        capture(folder, "today")
        tap("완료")
        seen("오늘 할 일을 모두 마쳤어요.")
        runBlocking {
            assertEquals("DONE", database.routineDao().occurrences().single().status)
            assertEquals(0, database.careDao().countAll())
        }
        tap("기록")
        tap("돌봄 완료")
        seen("화장실 상태 확인")
        capture(folder, "completed")
        tap("되돌리기")
        seen("완료한 돌봄이 없어요")
        tap("관찰 기록")
        tap("홈")
        seen("나비의 하루")
    }

    private fun verifyOptionalStoolCondition() {
        tap("빠른 기록 추가")
        tap("배변", description = "배변 기록 추가")
        seen("나비 · 배변 기록")
        seen("횟수 (회)")
        check(device.wait(Until.gone(By.text("대변 상태 (선택)")), 8_000L)) {
            "기본 소변 기록에서 대변 상태가 보입니다."
        }

        tap("대변")
        seen("대변 상태 (선택)")
        tap("무름")
        tap("기록 저장")
        seen("대변 1회 · 무름")
        backToRecordList()

        tap("기록 추가")
        tap("배변", description = "배변 기록 추가")
        tap("대변")
        tap("무름")
        seen("선택 해제")
        selectUrineAndWaitForStoolOptionsToHide()
        tap("대변")
        seen("대변 상태 (선택)")
        check(device.wait(Until.gone(By.text("선택 해제")), 8_000L)) {
            "대변으로 다시 전환했을 때 이전 상태 선택이 남아 있습니다."
        }
        selectUrineAndWaitForStoolOptionsToHide()
        tap("기록 저장")
        seen("소변 1회")

        val records = runBlocking { database.careDao().listForPet(petId) }
        assertEquals(2, records.size)
        val stool = records.single { it.eliminationKind == "STOOL" }
        assertEquals("ELIMINATION", stool.type)
        assertEquals("SOFT", stool.stoolCondition)
        assertEquals(1, stool.eliminationCount)
        val urine = records.single { it.eliminationKind == "URINE" }
        assertNull(urine.stoolCondition)
        assertEquals(1, urine.eliminationCount)
        backToRecordList()
    }

    private fun verifySavingOutsideThePreviousTypeFilter() {
        tap("유형: 전체")
        tap("식사")
        tap("기간: 7일")
        tap("오늘")
        tap("기록 추가")
        tap("음수", description = "음수 기록 추가")
        tap("미측정")
        tap("기록 저장")
        seen("음수량")
        seen("미측정")
        backToRecordList()
        seen("유형: 음수")
        seen("기록 1건")
    }

    private fun verifyRecentMealOutsideWaterFilter() {
        val original = CareDraft(
            petId = petId, type = CareType.FOOD, timezoneId = ZoneId.systemDefault().id,
            occurredAt = System.currentTimeMillis() - 10L * 86_400_000L,
            amount = "40", consumedAmount = "30", foodProductName = "기본 사료", note = "지난 관찰",
        ).toEntity()
        val dao = database.careDao()
        runBlocking { dao.insertAll(listOf(original)) }
        tap("기록 추가")
        tap("최근 사료 40g 불러오기")
        seen("나비 · 식사 기록")
        seen("기본 사료")
        runBlocking { assertEquals(1, dao.listForPet(petId).count { it.type == "FOOD" }) }
        tap("기록 저장")
        seen("나비의 식사 기록")
        val meals = runBlocking { dao.listForPet(petId).filter { it.type == "FOOD" } }
        assertEquals(2, meals.size)
        val saved = meals.single { it.id != original.id }
        assertEquals(original.foodServedMilli, saved.foodServedMilli)
        assertEquals(original.foodProductName, saved.foodProductName)
        assertNull(saved.foodConsumedMilli)
        assertTrue(saved.occurredAt > original.occurredAt)
        assertTrue(saved.note.isEmpty())
        assertEquals(original, meals.single { it.id == original.id })
    }

    private fun selectUrineAndWaitForStoolOptionsToHide() {
        val stoolOptions = By.text("대변 상태 (선택)")
        repeat(3) {
            tap("소변")
            if (device.wait(Until.gone(stoolOptions), 3_000L)) return
        }
        error("소변 선택 후에도 대변 상태 항목이 보입니다.")
    }

    private fun seed(mode: ThemeMode) = runBlocking {
        database.petDao().deleteAll()
        val now = System.currentTimeMillis()
        database.petDao().insert(
            PetEntity(
                id = petId, name = "나비", species = "CAT", breed = "",
                birthday = null, estimatedAgeYears = null, sex = "UNKNOWN",
                neuterStatus = "UNKNOWN", notes = "", photoFile = null,
                isArchived = false, createdAt = now, updatedAt = now,
            )
        )
        preferences.selectPet(petId)
        preferences.setThemeMode(mode)
    }

    // The emulator may put a launcher ANR over PetWorld after a wait has started.
    // Never dismiss a PetWorld error or an unrelated system dialog.
    private fun dismissLauncherAnr(): Boolean {
        if (!device.hasObject(By.pkg("android").textContains("Pixel Launcher isn't responding"))) return false
        val close = device.findObject(By.pkg("android").res("android", "aerr_close"))
            ?: device.findObject(By.pkg("android").text("Close app"))
            ?: return false
        return try {
            close.click()
            device.waitForIdle()
            true
        } catch (_: androidx.test.uiautomator.StaleObjectException) {
            false
        }
    }

    private fun backToRecordList() {
        dismissLauncherAnr()
        device.pressBack()
        var retried = false
        repeat(12) {
            val interrupted = dismissLauncherAnr()
            if (device.wait(Until.findObject(By.text("기록 추가")), 1_000) != null) return
            // Retry only when the launcher intercepted Back and the detail is still open.
            if (interrupted && !retried && device.currentPackageName == context.packageName &&
                device.hasObject(By.text("목록으로"))
            ) {
                retried = true
                device.pressBack()
            }
        }
        failWithScreen("UI-05 상세에서 기록 목록으로 돌아오지 못했습니다.")
    }

    private fun failWithScreen(message: String): Nothing {
        val folder = File(root, "diagnostics").apply { mkdirs() }
        device.takeScreenshot(File(folder, "failure.png"))
        device.dumpWindowHierarchy(File(folder, "failure.xml"))
        error(message)
    }

    private fun seen(text: String) {
        repeat(12) {
            dismissLauncherAnr()
            if (device.wait(Until.findObject(By.textContains(text)), 1_000) != null) return
        }
        failWithScreen("UI-05 화면 텍스트가 없습니다: $text")
    }

    private fun tap(text: String, description: String? = null) {
        val selector = description?.let { By.desc(it) } ?: By.text(text)
        repeat(5) {
            dismissLauncherAnr()
            val target = device.wait(Until.findObject(selector), 2_000)
            if (target != null) {
                try {
                    target.click()
                    device.waitForIdle()
                    return
                } catch (_: androidx.test.uiautomator.StaleObjectException) {
                    Thread.sleep(250)
                }
            }
        }
        failWithScreen("UI-05 버튼 클릭 실패: $text")
    }

    private fun capture(folder: File, name: String) {
        device.waitForIdle()
        Thread.sleep(400)
        val file = File(folder, "$name.png")
        repeat(5) {
            dismissLauncherAnr()
            if (device.currentPackageName == context.packageName &&
                device.takeScreenshot(file) && file.length() > 10_000 &&
                !dismissLauncherAnr() && device.currentPackageName == context.packageName
            ) return
            device.waitForIdle()
        }
        failWithScreen("UI-05 화면 PNG 저장 실패: $name")
    }
}
