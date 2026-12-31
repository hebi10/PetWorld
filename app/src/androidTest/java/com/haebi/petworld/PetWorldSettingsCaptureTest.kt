package com.haebi.petworld

import com.haebi.petworld.ui.theme.useCompactPetLayout
import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.haebi.petworld.data.GrowthFacts
import com.haebi.petworld.data.Prescription
import com.haebi.petworld.data.Prevention
import com.haebi.petworld.data.Symptom
import com.haebi.petworld.data.ThemePreferences
import com.haebi.petworld.data.Visit
import com.haebi.petworld.data.room.PetEntity
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.data.room.RoutineEntity
import com.haebi.petworld.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class PetWorldSettingsCaptureTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val database = PetWorldDatabase.get(context)
    private val preferences = ThemePreferences(context)
    private val root = File(context.getExternalFilesDir(null), "ui04-captures")

    @Test fun compactSettingsAndProfileManagerRemainUsable() {
        root.deleteRecursively()
        check(root.mkdirs())
        try {
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                seed(mode)
                runBlocking {
                    database.healthDao().insertAll(listOf("A", "B").map { name ->
                        Prevention("접종", "1차", "", "", "실시", "09:00")
                            .row("ui04-cat", name, LocalDate.now().toString())
                    })
                }
                val folder = File(root, mode.name.lowercase()).apply { mkdirs() }
                ActivityScenario.launch(MainActivity::class.java).use {
                    seen("나비의 하루")
                    tap("더보기")
                    seen("등록 2개")
                    seen("프로필 관리")
                    val layout = context.resources.configuration
                    val compact = useCompactPetLayout(layout.screenWidthDp, layout.fontScale)
                    val addLabel = if (compact) "추가" else "반려동물 추가"
                    check(device.wait(Until.hasObject(By.desc("반려동물 추가").enabled(true)), 6_000)) {
                        "반려동물 추가 동작을 찾을 수 없습니다."
                    }
                    check(device.hasObject(By.text(addLabel))) {
                        "현재 화면 크기에 맞는 반려동물 추가 문구가 보이지 않습니다."
                    }
                    seen("일정과 알림")
                    seen("이 기기 전체")
                    seen("데이터 관리")
                    seen("백업 상태")
                    seen("암호화 백업 생성")
                    seen("백업 파일 복원")
                    capture(folder, "S30-settings-compact")

                    tap("프로필 관리")
                    seen("나비")
                    seen("초코")
                    seen("프로필 보관")
                    seen("활성 프로필 (2)")
                    capture(folder, "S16-manager-compact")

                    tap("삭제 내용 확인")
                    seen("프로필 삭제 확인")
                    seen("생활 기록 0건")
                    seen("건강수첩 2건")
                    capture(folder, "S33-delete-first")
                    tap("취소")
                    seen("활성 프로필 (2)")
                    tap("삭제 내용 확인")
                    seen("프로필 삭제 확인")
                    seen("건강수첩 2건")
                    tap("계속")
                    seen("최종 삭제 확인")
                    seen("건강수첩 2건")
                    capture(folder, "S33-delete-final")
                    tap("취소")
                    seen("나비")
                    seen("초코")
                    capture(folder, "S16-manager-after-cancel")
                }
                assertTrue(File(folder, "S30-settings-compact.png").isFile)
                assertTrue(File(folder, "S16-manager-after-cancel.png").isFile)
                runBlocking { check(database.healthDao().forPet("ui04-cat").size == 2) }
                seed(mode)
                verifyHealthBook(mode)
            }
            verifyNextCareWithOverdueHealthTask()
        } finally {
            runBlocking {
                database.petDao().deleteAll()
                preferences.selectPet(null)
                preferences.setThemeMode(ThemeMode.SYSTEM)
            }
        }
        verifyEmptyStart()
    }

    private fun verifyNextCareWithOverdueHealthTask() {
        seed(ThemeMode.LIGHT)
        val today = LocalDate.now()
        val petId = "ui04-cat"
        val prevention = Prevention("접종", "1차", "", "", "예정", "09:00")
            .row(petId, "지난 접종", today.minusDays(1).toString())
        val routine = RoutineEntity(
            id = "ui04-next-care", petId = petId, title = "발톱 확인",
            startDate = today.plusDays(1).toString(), time = "10:00",
        )
        runBlocking {
            database.healthDao().insertAll(listOf(prevention))
            database.routineDao().putRoutine(routine)
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            seen("나비의 하루")
            seen("지난 일정 확인 · 1건")
            tap("다음 일정 보기")
            seen("일정 수정")
        }
    }

    // Keep the five settings captures intact. Health evidence has its own directory.
    private fun verifyHealthBook(mode: ThemeMode) {
        val folder = File(root, "health/${mode.name.lowercase()}").apply { check(mkdirs()) }
        val today = LocalDate.now()
        val pet = "ui04-cat"
        val start = today.minusDays(2).toString()
        val observation = Symptom("08:20", "평소보다 남김", "", "")
            .row(pet, "식사량 변화", today.minusDays(3).toString())
        val visit = Visit(
            clinic = "샘플 동물병원", reason = "식사량 변화", assessment = "",
            tests = "", prescription = "", status = "경과 관찰", followUp = "", time = "10:00",
            links = listOf(observation.id), careIds = emptyList(), category = "진료",
        ).row(pet, "상담 기록", start)
        val entries = listOf(
            GrowthFacts(today, today.minusDays(10), 2, "M").toRow(pet),
            Prevention("접종", "1차", "", "", "실시", "09:00")
                .row(pet, "접종 기록", today.minusDays(6).toString()),
            observation, visit,
            Prescription("처방전 참고", today.toString(), listOf("08:00", "20:00"), "보호자", visit.id)
                .row(pet, "처방 A", start),
        )
        runBlocking { database.healthDao().insertAll(entries) }
        ActivityScenario.launch(MainActivity::class.java).use {
            seen("나비의 하루")
            tap("건강")
            seen("나비의 체중·건강")
            tap("성장")
            seen("성장 정보 수정")
            seen("약 2개월")
            capture(folder, "01-growth")

            healthTopic("예방수첩")
            seen("접종·검진·구충 추가")
            seen("접종 기록")
            capture(folder, "02-prevention")
            verifyCancel("접종·검진·구충 추가", "나비의 예방 기록")

            healthTopic("증상·진료")
            seen("증상 기록")
            seen("상담 기록")
            capture(folder, "03-visit")
            verifyCancel("진료·검사 기록", "나비의 진료 기록")

            healthTopic("투약")
            seen("처방 등록")
            seen("처방 A")
            seen("투약 · 미확인")
            capture(folder, "04-medicine")
            val action = device.wait(Until.findObject(By.textContains("처방 A · 투약 여부 확인")), 4_000)
                ?: failWithScreen("미확인 회차를 여는 버튼을 찾지 못했어요.")
            tap(action.text)
            seen("나비의 투약 확인")
            seen("예정 일시")
            tap("취소")
            seen("처방 등록")
            verifyCancel("처방 등록", "나비의 처방 등록")

            healthTopic("진료 요약")
            seen("요약 만들기")
            tap("요약 만들기")
            seen("진료 요약 미리보기")
            seen("상담 목적")
            capture(folder, "05-report")
            tap("닫기")
            seen("요약 만들기")
            tap("기록")
            tap("날짜별 증상")
            seen("나비의 증상 · 7일")
            tap("08:20 · 식사량 변화")
            seen("나비의 증상")
            seen("관찰한 변화")
            tap("저장")
            seen("나비의 증상 · 7일")
            seen("08:20 · 식사량 변화")
            tap("닫기")
            seen("관찰 기록")
        }
        runBlocking {
            check(database.healthDao().forPet(pet).toSet() == entries.toSet())
            check(database.healthDao().forPet("ui04-dog").isEmpty())
            check(database.routineDao().routines().isEmpty())
        }
    }

    private fun healthTopic(label: String) {
        // A tall form may leave the selectors above the viewport.
        repeat(8) {
            if (device.hasObject(By.text(label))) {
                tap(label)
                return
            }
            scroll(false)
            device.waitForIdle()
        }
        failWithScreen("건강수첩 항목을 찾을 수 없습니다. $label")
    }

    private fun verifyCancel(button: String, heading: String) {
        tap(button)
        seen(heading)
        tap("취소")
        if (!device.wait(Until.gone(By.text(heading)), 4_000)) {
            failWithScreen("입력창이 닫히지 않았습니다. $heading")
        }
        seen(button)
    }

    private fun verifyEmptyStart() {
        val folder = File(root, "start").apply { mkdirs() }
        ActivityScenario.launch(MainActivity::class.java).use {
            seen("반려동물 등록")
            seen("백업 파일 복원")
            seen("나중에 하기")
            capture(folder, "welcome")
            tap("나중에 하기")
            seen("오늘의 돌봄")
            tap("통계")
            seen("기록 통계")
            capture(folder, "empty-stats")
            tap("반려동물 등록")
            seen("이름 (필수)")
            capture(folder, "unselected-profile")
            tap("소동물")
            tap("토끼")
            seen("세부 종")
            capture(folder, "rabbit")
            runBlocking {
                check(database.petDao().countAll() == 0)
                check(database.careDao().countAll() == 0)
                check(database.routineDao().routines().isEmpty())
                check(database.routineDao().occurrences().isEmpty())
            }
        }
    }

    private fun seed(mode: ThemeMode) = runBlocking {
        database.petDao().deleteAll()
        val now = System.currentTimeMillis()
        listOf("나비" to "ui04-cat", "초코" to "ui04-dog").forEach { (name, id) ->
            database.petDao().insert(
                PetEntity(
                    id = id,
                    name = name,
                    species = if (id == "ui04-cat") "CAT" else "DOG",
                    breed = "",
                    birthday = null,
                    estimatedAgeYears = null,
                    sex = "UNKNOWN",
                    neuterStatus = "UNKNOWN",
                    notes = "",
                    photoFile = null,
                    isArchived = false,
                    createdAt = now,
                    updatedAt = now,
                )
            )
        }
        preferences.selectPet("ui04-cat")
        preferences.setThemeMode(mode)
    }

    private fun dismissLauncherAnr(): Boolean {
        try {
            if (!device.hasObject(By.pkg("android").textContains("Pixel Launcher isn't responding"))) {
                return false
            }
            val close = device.findObject(By.pkg("android").res("android", "aerr_close"))
                ?: device.findObject(By.pkg("android").text("Close app"))
                ?: return false
            close.click()
            device.waitForIdle()
        } catch (_: androidx.test.uiautomator.StaleObjectException) {
            // The emulator's launcher dialog can close while it is being inspected.
        }
        return true
    }

    private fun failWithScreen(message: String): Nothing {
        val folder = File(root, "diagnostics").apply { mkdirs() }
        device.takeScreenshot(File(folder, "failure.png"))
        device.dumpWindowHierarchy(File(folder, "failure.xml"))
        error(message)
    }

    private fun seen(text: String) {
        repeat(12) { attempt ->
            dismissLauncherAnr()
            if (device.wait(Until.findObject(By.textContains(text)), 1_000) != null) return
            if (attempt >= 2) scroll(attempt < 7)
        }
        failWithScreen("UI-04 화면에 해당 문구가 없습니다: $text")
    }

    private fun tap(text: String) {
        repeat(8) { attempt ->
            dismissLauncherAnr()
            val target = device.wait(Until.findObject(By.text(text)), 3_000)
            if (target != null) {
                try {
                    target.click()
                    device.waitForIdle()
                    return
                } catch (_: androidx.test.uiautomator.StaleObjectException) {
                    Thread.sleep(200)
                }
            }
            if (dismissLauncherAnr()) return@repeat
            scroll(attempt < 4)
        }
        failWithScreen("UI-04 버튼 클릭 실패: $text")
    }

    private fun scroll(down: Boolean) {
        val x = device.displayWidth / 2
        val a = device.displayHeight / 3
        val b = device.displayHeight * 2 / 3
        device.swipe(x, if (down) b else a, x, if (down) a else b, 20)
    }

    private fun capture(folder: File, name: String) {
        device.waitForIdle()
        Thread.sleep(350)
        val file = File(folder, "$name.png")
        repeat(8) {
            dismissLauncherAnr()
            if (device.currentPackageName == context.packageName) {
                check(device.takeScreenshot(file) && file.length() > 10_000) {
                    "UI-04 캡처 실패: $name"
                }
                if (!dismissLauncherAnr() && device.currentPackageName == context.packageName) return
            }
            Thread.sleep(400)
        }
        failWithScreen("UI-04 캡처 시 앱이 전면에 없습니다: $name")
    }
}
