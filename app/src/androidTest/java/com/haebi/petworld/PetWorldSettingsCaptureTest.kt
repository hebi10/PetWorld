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
import com.haebi.petworld.data.ThemePreferences
import com.haebi.petworld.data.room.PetEntity
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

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
                    seen("프로필을 삭제하시겠습니까?")
                    capture(folder, "S33-delete-first")
                    tap("계속")
                    seen("최종 삭제 확인")
                    capture(folder, "S33-delete-final")
                    tap("취소")
                    seen("나비")
                    seen("초코")
                    capture(folder, "S16-manager-after-cancel")
                }
                assertTrue(File(folder, "S30-settings-compact.png").isFile)
                assertTrue(File(folder, "S16-manager-after-cancel.png").isFile)
            }
        } finally {
            runBlocking {
                database.petDao().deleteAll()
                preferences.selectPet(null)
                preferences.setThemeMode(ThemeMode.SYSTEM)
            }
        }
        verifyEmptyStart()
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
