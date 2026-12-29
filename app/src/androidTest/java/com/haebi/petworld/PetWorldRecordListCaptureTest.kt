package com.haebi.petworld

import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import android.content.Context
import com.haebi.petworld.data.CareDraft
import com.haebi.petworld.data.CareType
import com.haebi.petworld.data.ThemePreferences
import com.haebi.petworld.data.toEntity
import com.haebi.petworld.data.room.PetEntity
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class PetWorldRecordListCaptureTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val preferences = ThemePreferences(context)
    private val database = PetWorldDatabase.get(context)
    private val root = File(context.getExternalFilesDir(null), "record-list-qa")

    @Test fun captureRecordFiltersAndRowsInBothThemes() {
        root.deleteRecursively()
        check(root.mkdirs())
        try {
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                seed(mode)
                val folder = File(root, mode.name.lowercase()).apply { mkdirs() }
                ActivityScenario.launch(MainActivity::class.java).use {
                    seen("나비의 하루")
                    val overview = File(root, "overview-${mode.name.lowercase()}").apply { mkdirs() }
                    capture(overview, "home")
                    tap("건강")
                    seen("다가오는 일정")
                    seen("최근 체중 4.5kg")
                    capture(overview, "health")
                    tap("통계")
                    seen("30일 중")
                    seen("일 측정 · 2건")
                    seen("최근 측정 4.5kg")
                    capture(overview, "stats")
                    tap("기록")
                    seen("나비의 생활 기록")
                    seen("기간: 7일")
                    seen("유형: 전체")
                    seen("기록 6건")
                    seen("120mL")
                    val config = context.resources.configuration
                    if (config.fontScale <= 1f && config.screenHeightDp >= 640) {
                        val types = By.text(java.util.regex.Pattern.compile("식사|음수|배변|활동|체중"))
                        check(device.findObjects(types).count { !it.visibleBounds.isEmpty } >= 3) {
                            "기본 글자 크기의 기록 첫 화면에 세 줄 이상 보여야 합니다."
                        }
                    }
                    capture(folder, "S11-record-list")

                    tap("기간: 7일")
                    seen("조회 기간")
                    seen("7일 · 선택됨")
                    capture(folder, "S13-range-picker")
                    tap("닫기")
                    seen("기간: 7일")
                    tap("기간: 7일")
                    tap("오늘")
                    seen("기간: 오늘")

                    tap("유형: 전체")
                    seen("기록 유형")
                    seen("전체 유형 · 선택됨")
                    capture(folder, "S13-type-picker")
                    tap("닫기")
                    seen("유형: 전체")
                    tap("유형: 전체")
                    tap("음수")
                    seen("유형: 음수")
                    seen("기록 1건")
                    capture(folder, "S11-water-filtered")

                    tap("기간: 오늘")
                    tap("7일")
                    tap("유형: 음수")
                    tap("전체 유형")
                    seen("기록 6건")
                    capture(folder, "S11-filter-reset")

                    tap("120mL")
                    seen("나비의 음수 기록")
                    seen("발생 시각")
                    seen("시간대")
                    seen(ZoneId.systemDefault().id)
                    seen("관찰 메모")
                    seen("아침에 물을 잘 마셨어요.")
                    seen("수정 내역 없음")
                    capture(folder, "S12-record-detail")
                    tap("수정")
                    seen("나비 · 음수 수정")
                    seen("변경 저장")
                    seen("120")
                    capture(folder, "S12-record-edit")
                    tap("닫기")
                    seen("나비의 음수 기록")
                    tap("삭제 내용 확인")
                    seen("나비의 음수 기록을 삭제할까요?")
                    seen("삭제 대상 · 음수 기록")
                    seen("기록 값")
                    seen("120mL")
                    seen("삭제한 기록은 복구할 수 없으며")
                    capture(folder, "S33-record-delete-dialog")
                    tap("취소")
                    seen("120mL")
                    tap("목록으로")
                    seen("기록 6건")
                    if (mode == ThemeMode.LIGHT) verifyHistoryKeepsItsLoadedPage()
                }
                assertTrue(File(folder, "S11-record-list.png").isFile)
                assertTrue(File(folder, "S13-range-picker.png").isFile)
                assertTrue(File(folder, "S13-type-picker.png").isFile)
                assertTrue(File(folder, "S12-record-detail.png").isFile)
                assertTrue(File(folder, "S12-record-edit.png").isFile)
                assertTrue(File(folder, "S33-record-delete-dialog.png").isFile)
            }
        } finally {
            runBlocking {
                database.petDao().deleteAll()
                preferences.selectPet(null)
                preferences.setThemeMode(ThemeMode.SYSTEM)
            }
        }
    }

    private fun verifyHistoryKeepsItsLoadedPage() {
        val now = System.currentTimeMillis()
        runBlocking {
            val extra = (1..65).map { index ->
                CareDraft(
                    petId = "ui03-cat",
                    type = CareType.WATER,
                    occurredAt = now - (20L + index) * 60_000L,
                    timezoneId = ZoneId.systemDefault().id,
                    amount = (1_000 + index).toString(),
                ).toEntity(now = now)
            }
            database.careDao().insertAll(extra)
        }
        seen("기록 71건")
        val olderRecord = "1058mL"
        val row = By.text(olderRecord)
        for (attempt in 1..40) {
            if (device.hasObject(row)) break
            val timeline = checkNotNull(device.findObject(By.scrollable(true)))
            timeline.scroll(Direction.DOWN, 0.85f)
            device.waitForIdle()
            if (!device.hasObject(row)) device.wait(Until.hasObject(row), 200L)
        }
        tap(olderRecord)
        seen("나비의 음수 기록")
        device.pressBack()
        check(device.wait(Until.hasObject(row), 12_000L)) {
            "상세 화면에서 돌아왔을 때 이전에 불러온 기록 위치가 유지되지 않았습니다."
        }
    }

    private fun seed(mode: ThemeMode) = runBlocking {
        database.petDao().deleteAll()
        val now = System.currentTimeMillis()
        database.petDao().insert(PetEntity(
            id = "ui03-cat", name = "나비", species = "CAT", breed = "",
            birthday = null, estimatedAgeYears = null, sex = "UNKNOWN",
            neuterStatus = "UNKNOWN", notes = "", photoFile = null,
            isArchived = false, createdAt = now, updatedAt = now,
        ))
        preferences.selectPet("ui03-cat")
        preferences.setThemeMode(mode)
        val zone = ZoneId.systemDefault().id
        val samples = listOf(
            CareDraft(petId = "ui03-cat", type = CareType.FOOD,
                occurredAt = now - 120_000L, timezoneId = zone,
                amount = "40", consumedAmount = "30"),
            CareDraft(petId = "ui03-cat", type = CareType.WATER,
                occurredAt = now - 60_000L, timezoneId = zone, amount = "120",
                note = "아침에 물을 잘 마셨어요."),
            CareDraft(petId = "ui03-cat", type = CareType.ELIMINATION,
                occurredAt = now - 180_000L, timezoneId = zone, amount = "1"),
            CareDraft(petId = "ui03-cat", type = CareType.ACTIVITY,
                occurredAt = now - 240_000L, timezoneId = zone, amount = "25"),
            CareDraft(petId = "ui03-cat", type = CareType.WEIGHT,
                occurredAt = now - 300_000L, timezoneId = zone, amount = "4.5"),
            CareDraft(petId = "ui03-cat", type = CareType.WEIGHT,
                occurredAt = now - 86_400_000L, timezoneId = zone, amount = "4.4"),
        )
        samples.forEach { database.careDao().insert(it.toEntity(now = now)) }
    }

    private fun recoverSystemAnr() {
        repeat(2) {
            val setup = device.wait(
                Until.findObject(By.textContains("com.google.android.googlesdksetup")),
                400,
            )
            val launcher = device.findObject(By.textContains("Pixel Launcher"))
            if (setup == null && launcher == null) return
            val close = device.findObject(By.text("Close app"))
            val wait = device.findObject(By.text("Wait"))
            when {
                close != null -> close.click()
                wait != null -> wait.click()
                else -> return
            }
            device.waitForIdle()
        }
    }

    private fun seen(label: String) {
        repeat(10) {
            recoverSystemAnr()
            if (device.wait(Until.findObject(By.textContains(label)), 2_500) != null) {
                return
            }
        }
        val folder = File(root, "diagnostics").apply { mkdirs() }
        val id = System.currentTimeMillis()
        device.takeScreenshot(File(folder, "$id.png"))
        device.dumpWindowHierarchy(File(folder, "$id.xml"))
        throw IllegalStateException("화면에 필요한 텍스트가 없습니다: $label (diagnostics/$id)")
    }

    private fun tap(label: String) {
        repeat(4) {
            recoverSystemAnr()
            val target = device.wait(Until.findObject(By.text(label)), 4_000)
            if (target != null) {
                try {
                    target.click()
                    device.waitForIdle()
                    return
                } catch (_: androidx.test.uiautomator.StaleObjectException) {
                    Thread.sleep(200)
                }
            }
        }
        error("UI-03 조작 실패: $label")
    }

    private fun capture(folder: File, name: String) {
        recoverSystemAnr()
        device.waitForIdle()
        Thread.sleep(350)
        val target = File(folder, "$name.png")
        check(device.takeScreenshot(target) && target.length() > 10_000) {
            "화면 PNG 저장 실패: $name"
        }
    }
}
