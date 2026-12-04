import { assertEquals } from "jsr:@std/assert";
import { buildScenario, listScenarioNames } from "../scenarios.ts";
import {
  PNS_TASK_PAYLOAD_MAX_BYTES,
  PNS_TASK_TYPE_BY_SCENARIO,
  type PnsScenarioName,
  validatePnsTaskCreate,
} from "../task_contract.ts";

function requestFor(scenarioName: PnsScenarioName) {
  const gamePackage = "com.global.ztmslg";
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
      safety_class: scenarioName === "daily_quests"
        ? "bounded_claims"
        : "read_only",
      steps,
    },
  };
}

Deno.test("every reviewed scenario produces a valid PnS task contract", () => {
  for (const name of listScenarioNames() as PnsScenarioName[]) {
    const result = validatePnsTaskCreate(requestFor(name));
    assertEquals(result.ok, true, name);
  }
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

[executed on device: Debian (eb4108a3-7d1c-4c16-8ebb-3e44f93e76dc)]