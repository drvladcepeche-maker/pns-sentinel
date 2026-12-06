import { assertEquals } from "jsr:@std/assert";
import { buildScenario, listScenarioNames, SCENARIOS } from "../scenarios.ts";
import {
  PNS_TASK_PAYLOAD_MAX_BYTES,
  PNS_TASK_TYPE_BY_SCENARIO,
  type PnsScenarioName,
  isInteractiveWorkerCompatible,
  validatePnsTaskCreate,
} from "../task_contract.ts";

function requestFor(scenarioName: PnsScenarioName) {
  const gamePackage = "com.global.ztmslg";
  if (SCENARIOS[scenarioName].interactive) throw new Error("Expected fixed scenario preset");
  const steps = buildScenario(scenarioName, gamePackage);
  if (!steps) throw new Error("Expected reviewed scenario");
  return {
    schema_version: 1,
    task_type: PNS_TASK_TYPE_BY_SCENARIO[scenarioName],
    idempotency_key: "pns-test-0001",
    payload: {
      schema_version: 1,
      game_package: gamePackage,
      scenario_name: scenarioName,
      safety_class: SCENARIOS[scenarioName].safety,
      steps,
    },
  };
}

Deno.test("every reviewed scenario produces a valid PNS Sentinel task contract", () => {
  for (const name of listScenarioNames() as PnsScenarioName[]) {
    if (SCENARIOS[name].interactive) continue;
    const result = validatePnsTaskCreate(requestFor(name));
    assertEquals(result.ok, true, name);
  }
});


type InteractiveScenario = "field_exploration" | "resource_march" | "daily_quest_action";

function interactiveRequestFor(
  scenarioName: InteractiveScenario,
  steps: Record<string, unknown>[],
) {
  const gamePackage = "com.global.ztmslg";
  return {
    schema_version: 1,
    task_type: PNS_TASK_TYPE_BY_SCENARIO[scenarioName],
    idempotency_key: "pns-interactive-01",
    payload: {
      schema_version: 1,
      game_package: gamePackage,
      scenario_name: scenarioName,
      safety_class: "interactive_ui",
      steps,
    },
  };
}

function validResourceMarchSteps(): Record<string, unknown>[] {
  return [
    { type: "launch_app", package_name: "com.global.ztmslg" },
    { type: "wait", duration_ms: 2_000 },
    { type: "ensure_city" },
    { type: "tap_ocr_word", text: "Карта" },
    { type: "wait", duration_ms: 1_000 },
    { type: "assert_screen", category: "map" },
    { type: "capture_ui" },
    { type: "tap_relative", x: 5_000, y: 5_000 },
    { type: "wait", duration_ms: 800 },
    { type: "capture_ui" },
    { type: "tap_ocr_word", text: "Собрать" },
    { type: "wait", duration_ms: 1_000 },
    { type: "assert_screen", category: "map" },
    { type: "capture_ui" },
  ];
}

function validDailyQuestActionSteps(): Record<string, unknown>[] {
  return [
    { type: "launch_app", package_name: "com.global.ztmslg" },
    { type: "wait", duration_ms: 2_000 },
    { type: "ensure_city" },
    { type: "tap_ocr_word", text: "Квесты" },
    { type: "wait", duration_ms: 800 },
    { type: "assert_screen", category: "quests" },
    { type: "capture_ui" },
    { type: "back" },
    { type: "assert_screen", category: "city" },
    { type: "tap_ocr_word", text: "Карта" },
    { type: "wait", duration_ms: 800 },
    { type: "assert_screen", category: "map" },
    { type: "capture_ui" },
    { type: "tap_relative", x: 5_000, y: 5_000 },
    { type: "capture_ui" },
    { type: "tap_ocr_word", text: "Собрать" },
    { type: "capture_ui" },
    { type: "back" },
    { type: "assert_screen", category: "city" },
    { type: "tap_ocr_word", text: "Квесты" },
    { type: "wait", duration_ms: 800 },
    { type: "assert_screen", category: "quests" },
    { type: "capture_ui" },
  ];
}


Deno.test("interactive tasks require every enabled Worker to report a compatible build", () => {
  const compatible = {
    protocol: "pns-worker/0.1",
    app_version: "1.0.16-pns-sentinel",
    game_package: "com.global.ztmslg",
  };
  assertEquals(isInteractiveWorkerCompatible(compatible, "com.global.ztmslg"), true);
  assertEquals(isInteractiveWorkerCompatible({
    ...compatible,
    app_version: "1.0.15-pns-sentinel",
  }, "com.global.ztmslg"), false);
  assertEquals(isInteractiveWorkerCompatible({
    ...compatible,
    game_package: "com.example.other",
  }, "com.global.ztmslg"), false);
  assertEquals(isInteractiveWorkerCompatible({}, "com.global.ztmslg"), false);
  assertEquals(isInteractiveWorkerCompatible(null, "com.global.ztmslg"), false);
});

Deno.test("interactive resource march requires fresh map observations and a gather action", () => {
  const request = interactiveRequestFor("resource_march", validResourceMarchSteps());
  assertEquals(validatePnsTaskCreate(request).ok, true);
  request.payload.safety_class = "read_only";
  assertEquals(validatePnsTaskCreate(request).ok, false);
  request.payload.safety_class = "interactive_ui";
  request.payload.steps[10] = { type: "tap_ocr_word", text: "Награда" };
  assertEquals(validatePnsTaskCreate(request).ok, false);
});

Deno.test("daily quest action must observe quest progress after resource gathering", () => {
  const request = interactiveRequestFor("daily_quest_action", validDailyQuestActionSteps());
  assertEquals(validatePnsTaskCreate(request).ok, true);
  request.payload.steps = request.payload.steps.filter((_, index) => index !== 21 && index !== 22);
  assertEquals(validatePnsTaskCreate(request).ok, false);
});

Deno.test("interactive tasks reject stale observations, purchase selectors, and missing final evidence", () => {
  const stale = validResourceMarchSteps();
  stale.splice(7, 0, { type: "wait", duration_ms: 6_000 });
  assertEquals(validatePnsTaskCreate(interactiveRequestFor("resource_march", stale)).ok, false);

  const purchase = validResourceMarchSteps();
  purchase[10] = { type: "tap_ocr_word", text: "Купить" };
  assertEquals(validatePnsTaskCreate(interactiveRequestFor("resource_march", purchase)).ok, false);

  const noFinalObservation = validResourceMarchSteps().slice(0, 12);
  assertEquals(validatePnsTaskCreate(interactiveRequestFor("resource_march", noFinalObservation)).ok, false);
});

Deno.test("interactive field exploration remains bounded and observation-led", () => {
  const steps = [
    { type: "launch_app", package_name: "com.global.ztmslg" },
    { type: "wait", duration_ms: 1_000 },
    { type: "ensure_city" },
    { type: "tap_ocr_word", text: "Карта" },
    { type: "assert_screen", category: "map" },
    { type: "capture_ui" },
  ];
  assertEquals(validatePnsTaskCreate(interactiveRequestFor("field_exploration", steps)).ok, true);
  const unsafe = [...steps];
  unsafe[3] = { type: "tap_ocr_word", text: "Премиум" };
  assertEquals(validatePnsTaskCreate(interactiveRequestFor("field_exploration", unsafe)).ok, false);
});

Deno.test("quests task uses the actual in-game menu selector", () => {
  const request = requestFor("quests_overview");
  assertEquals(request.payload.steps?.[3], {
    type: "tap_ocr_word",
    text: "Квесты",
  });
  assertEquals(validatePnsTaskCreate(request).ok, true);
});

Deno.test("daily quests is the only bounded-claims scenario and has a fixed claim cap", () => {
  const request = requestFor("daily_quests");
  assertEquals(request.payload.safety_class, "bounded_claims");
  assertEquals(request.payload.steps[6], {
    type: "tap_ocr_word",
    text: "Суточный",
  });
  assertEquals(request.payload.steps[9], {
    type: "daily_quest_claims",
    max_claims: 5,
  });
  assertEquals(validatePnsTaskCreate(request).ok, true);
  request.payload.safety_class = "read_only" as never;
  assertEquals(validatePnsTaskCreate(request).ok, false);
  request.payload.safety_class = "bounded_claims";
  request.payload.steps[9] = { type: "daily_quest_claims", max_claims: 50 };
  assertEquals(validatePnsTaskCreate(request).ok, false);
});

Deno.test("bounded claims cannot be assigned to read-only scenarios", () => {
  const request = requestFor("city_check");
  request.payload.safety_class = "bounded_claims" as never;
  const result = validatePnsTaskCreate(request);
  assertEquals(result.ok, false);
  if (!result.ok) {
    assertEquals(
      result.errors.some((error) => error.code === "safety_class_not_allowed"),
      true,
    );
  }
});

Deno.test("unknown task types fail closed", () => {
  const request = requestFor("city_check");
  request.task_type = "upgrade_everything" as never;
  const result = validatePnsTaskCreate(request);
  assertEquals(result.ok, false);
  if (!result.ok) {
    assertEquals(
      result.errors.some((e) => e.code === "unsupported_task_type"),
      true,
    );
  }
});

Deno.test("unknown scenarios fail closed", () => {
  const request = requestFor("city_check");
  request.payload.scenario_name = "custom" as never;
  const result = validatePnsTaskCreate(request);
  assertEquals(result.ok, false);
  if (!result.ok) {
    assertEquals(
      result.errors.some((e) => e.code === "unknown_scenario"),
      true,
    );
  }
});

Deno.test("state-changing tasks are rejected", () => {
  const request = requestFor("city_check");
  request.payload.safety_class = "state_changing" as never;
  const result = validatePnsTaskCreate(request);
  assertEquals(result.ok, false);
  if (!result.ok) {
    assertEquals(
      result.errors.some((e) => e.code === "safety_class_not_allowed"),
      true,
    );
  }
});

Deno.test("altered scenario steps are rejected", () => {
  const request = requestFor("quests_overview");
  request.payload.steps[3] = { type: "tap_ocr_word", text: "Награда" };
  const result = validatePnsTaskCreate(request);
  assertEquals(result.ok, false);
  if (!result.ok) {
    assertEquals(
      result.errors.some((e) => e.code === "scenario_steps_mismatch"),
      true,
    );
  }
});

Deno.test("additional payload fields are rejected", () => {
  const request = requestFor("city_check");
  (request.payload as Record<string, unknown>).debug = true;
  const result = validatePnsTaskCreate(request);
  assertEquals(result.ok, false);
  if (!result.ok) {
    assertEquals(
      result.errors.some((e) => e.code === "invalid_payload_fields"),
      true,
    );
  }
});

Deno.test("invalid Android package names are rejected", () => {
  const request = requestFor("city_check");
  request.payload.game_package = "../system";
  const result = validatePnsTaskCreate(request);
  assertEquals(result.ok, false);
  if (!result.ok) {
    assertEquals(
      result.errors.some((e) => e.code === "invalid_game_package"),
      true,
    );
  }
});

Deno.test("invalid idempotency keys are rejected", () => {
  const request = requestFor("city_check");
  request.idempotency_key = "bad key";
  const result = validatePnsTaskCreate(request);
  assertEquals(result.ok, false);
  if (!result.ok) {
    assertEquals(
      result.errors.some((e) => e.code === "invalid_idempotency_key"),
      true,
    );
  }
});

Deno.test("inherited object property names are not accepted as scenarios", () => {
  for (const scenarioName of ["__proto__", "constructor", "toString"]) {
    const request = requestFor("city_check");
    request.payload.scenario_name = scenarioName as never;
    const result = validatePnsTaskCreate(request);
    assertEquals(result.ok, false, scenarioName);
    if (!result.ok) {
      assertEquals(
        result.errors.some((e) => e.code === "unknown_scenario"),
        true,
      );
    }
  }
});

Deno.test("oversized requests are rejected", () => {
  const request = requestFor("city_check");
  (request.payload as Record<string, unknown>).extraText = "x".repeat(
    PNS_TASK_PAYLOAD_MAX_BYTES,
  );
  const result = validatePnsTaskCreate(request);
  assertEquals(result.ok, false);
  if (!result.ok) {
    assertEquals(
      result.errors.some((e) => e.code === "payload_too_large"),
      true,
    );
  }
});
