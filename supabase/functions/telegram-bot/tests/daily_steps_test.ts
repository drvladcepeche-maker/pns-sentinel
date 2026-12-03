import { assertEquals } from "jsr:@std/assert";
import { resolveDailyRoutine, validateDailySteps } from "../daily_steps.ts";

Deno.test("accepts launch, OCR selector and screen assertion for the selected game", () => {
  assertEquals(validateDailySteps([
    { type: "launch_app", package_name: "com.global.ztmslg" },
    { type: "wait", duration_ms: 1000 },
    { type: "assert_screen", category: "city" },
    { type: "tap_ocr_word", text: "Детали" },
    { type: "capture_ui" },
  ]), null);
});

Deno.test("accepts a selected clone package and the legacy launch alias", () => {
  assertEquals(validateDailySteps([{ type: "launch_app", package_name: "com.example.clone" }], "com.example.clone"), null);
  assertEquals(validateDailySteps([{ type: "launch_app", package_name: "com.global.ztmslg" }], "com.example.clone"), null);
});

Deno.test("rejects launch requests for unrelated apps", () => {
  assertEquals(validateDailySteps([{ type: "launch_app", package_name: "com.android.settings" }]), "Шаг 1: launch_app разрешён только для выбранного пакета игры.");
});

Deno.test("rejects multiword OCR selectors", () => {
  assertEquals(validateDailySteps([{ type: "tap_ocr_word", text: "Данные здания" }]), "Шаг 1: tap_ocr_word требует одно слово длиной до 120 символов.");
});

Deno.test("rejects unknown screen categories", () => {
  assertEquals(validateDailySteps([{ type: "assert_screen", category: "purchase" }]), "Шаг 1: assert_screen требует допустимую категорию экрана.");
});

Deno.test("rejects out-of-range screen coordinates", () => {
  assertEquals(validateDailySteps([{ type: "tap_relative", x: 10001, y: 200 }]), "Шаг 1: x и y должны быть целыми координатами 0–10000.");
});


Deno.test("daily routine resolver rejects an unconfigured empty routine", () => {
  const result = resolveDailyRoutine({});
  assertEquals(result.steps, []);
  assertEquals(result.error, "Сценарий не настроен: задание не создано.");
});

Deno.test("daily routine resolver permits launch-only for the selected game", () => {
  const result = resolveDailyRoutine({ game_package: "com.example.clone" });
  assertEquals(result.selectedGamePackage, "com.example.clone");
  assertEquals(result.steps, [{ type: "launch_app", package_name: "com.example.clone" }]);
  assertEquals(result.error, null);
});

Deno.test("daily routine resolver revalidates stored steps against selected game package", () => {
  const result = resolveDailyRoutine({
    game_package: "com.example.clone",
    daily_steps: [
      { type: "launch_app", package_name: "com.android.settings" },
    ],
  });
  assertEquals(result.error, "Шаг 1: launch_app разрешён только для выбранного пакета игры.");
});

Deno.test("daily routine resolver accepts a valid saved routine", () => {
  const result = resolveDailyRoutine({
    game_package: "com.example.clone",
    daily_steps: [
      { type: "launch_app", package_name: "com.example.clone" },
      { type: "wait", duration_ms: 1000 },
      { type: "assert_screen", category: "city" },
      { type: "capture_ui" },
    ],
  });
  assertEquals(result.error, null);
  assertEquals(result.steps.length, 4);
});
