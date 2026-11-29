import { assertEquals, assertExists } from "jsr:@std/assert";
import { buildScenario, listScenarioNames, SCENARIOS } from "../scenarios.ts";
import { validateDailySteps } from "../daily_steps.ts";

Deno.test("scenario catalog exposes only named read-only presets", () => {
  assertEquals(listScenarioNames(), [
    "city_check", "screen_snapshot", "quests_overview", "events_overview",
    "heroes_overview", "world_map_overview", "shooter_camp_roundtrip",
  ]);
  for (const scenario of Object.values(SCENARIOS)) assertEquals(scenario.safety, "read_only");
});

Deno.test("every preset contains only explicitly approved navigation and observation steps", () => {
  const allowedTypes = new Set(["launch_app", "wait", "assert_screen", "capture_ui", "tap_coordinates", "tap_ocr_word", "back"]);
  for (const name of listScenarioNames()) {
    const steps = buildScenario(name, "com.global.ztmslg");
    assertExists(steps);
    for (const step of steps) assertEquals(allowedTypes.has(String(step.type)), true, `${name} contains disallowed step ${String(step.type)}`);
  }
});

Deno.test("city check launches, asserts city, and captures without gestures", () => {
  const steps = buildScenario("city_check", "com.global.ztmslg");
  assertExists(steps);
  assertEquals(steps.length, 4);
  assertEquals(steps[0], { type: "launch_app", package_name: "com.global.ztmslg" });
  assertEquals(steps[2], { type: "assert_screen", category: "city" });
  assertEquals(steps[3], { type: "capture_ui" });
  assertEquals(validateDailySteps(steps), null);
});

Deno.test("screen snapshot contains no taps, swipes, or Back actions", () => {
  const steps = buildScenario("screen_snapshot", "com.global.ztmslg");
  assertExists(steps);
  assertEquals(steps.length, 3);
  assertEquals(steps.some((step) => ["tap_coordinates", "tap_relative", "tap_point", "tap_text", "tap_ocr_word", "tap_description", "swipe", "back"].includes(String(step.type))), false);
  assertEquals(validateDailySteps(steps), null);
});

Deno.test("shooter camp roundtrip exactly matches the physically verified 16-step cycle", () => {
  const steps = buildScenario("shooter_camp_roundtrip", "com.global.ztmslg");
  assertExists(steps);
  assertEquals(steps.length, 16);
  assertEquals(steps[2], { type: "assert_screen", category: "city" });
  assertEquals(steps[3], { type: "tap_coordinates", x: 363, y: 625 });
  assertEquals(steps[5], { type: "tap_coordinates", x: 234, y: 730 });
  assertEquals(steps[7], { type: "assert_screen", category: "building" });
  assertEquals(steps[9], { type: "back" });
  assertEquals(steps[10], { type: "back" });
  assertEquals(steps[12], { type: "tap_coordinates", x: 200, y: 900 });
  assertEquals(steps[14], { type: "assert_screen", category: "city" });
  assertEquals(validateDailySteps(steps), null);
});

Deno.test("unknown scenario names cannot create a job", () => {
  assertEquals(buildScenario("upgrade_everything", "com.global.ztmslg"), null);
});

Deno.test("all presets use the selected game package", () => {
  for (const name of listScenarioNames()) {
    const steps = buildScenario(name, "com.example.selectedgame");
    assertExists(steps);
    assertEquals(steps[0], { type: "launch_app", package_name: "com.example.selectedgame" });
    assertEquals(validateDailySteps(steps, "com.example.selectedgame"), null);
  }
});

Deno.test("section inspection presets use one exact OCR menu word and assert the target screen", () => {
  const cases = [
    ["quests_overview", "Задания", "quests"],
    ["events_overview", "События", "events"],
    ["heroes_overview", "Герои", "heroes"],
    ["world_map_overview", "Карта", "map"],
  ] as const;
  for (const [name, word, category] of cases) {
    const steps = buildScenario(name, "com.global.ztmslg");
    assertExists(steps);
    assertEquals(steps.length, 11);
    assertEquals(steps[3], { type: "tap_ocr_word", text: word });
    assertEquals(steps[5], { type: "assert_screen", category });
    assertEquals(steps[7], { type: "back" });
    assertEquals(steps[9], { type: "assert_screen", category: "city" });
    assertEquals(validateDailySteps(steps), null);
  }
});
