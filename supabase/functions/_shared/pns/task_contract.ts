import { buildPnsScenario, PNS_PNS_SCENARIOS, type ScenarioStep } from "./scenarios.ts";

export const PNS_TASK_SCHEMA_VERSION = 1 as const;
export const PNS_TASK_PAYLOAD_MAX_BYTES = 32 * 1024;

export const PNS_TASK_TYPE_BY_SCENARIO = {
  city_check: "observe_city",
  screen_snapshot: "observe_screen",
  quests_overview: "inspect_quests",
  daily_quests: "execute_daily_quests",
  events_overview: "inspect_events",
  heroes_overview: "inspect_heroes",
  world_map_overview: "inspect_world_map",
  shooter_camp_roundtrip: "inspect_building",
} as const;

export type PnsScenarioName = keyof typeof PNS_TASK_TYPE_BY_SCENARIO;
export type PnsTaskType = typeof PNS_TASK_TYPE_BY_SCENARIO[PnsScenarioName];

export type PnsTaskCreateRequest = {
  schema_version: typeof PNS_TASK_SCHEMA_VERSION;
  task_type: PnsTaskType;
  idempotency_key: string;
  payload: {
    schema_version: typeof PNS_TASK_SCHEMA_VERSION;
    game_package: string;
    scenario_name: PnsScenarioName;
    safety_class: "read_only" | "bounded_claims";
    steps: ScenarioStep[];
  };
};

export type PnsValidationError = {
  code: string;
  message: string;
};

export type PnsValidationResult =
  | { ok: true; value: PnsTaskCreateRequest }
  | { ok: false; errors: PnsValidationError[] };

const TASK_TYPES = new Set<string>(Object.values(PNS_TASK_TYPE_BY_SCENARIO));
const PACKAGE_PATTERN = /^[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+$/;
const IDEMPOTENCY_PATTERN = /^[A-Za-z0-9._:-]{8,128}$/;

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function hasExactKeys(
  value: Record<string, unknown>,
  expected: string[],
): boolean {
  const actual = Object.keys(value).sort();
  return actual.length === expected.length &&
    actual.every((key, index) => key === [...expected].sort()[index]);
}

function jsonEqual(left: unknown, right: unknown): boolean {
  if (left === right) return true;
  if (Array.isArray(left) || Array.isArray(right)) {
    if (
      !Array.isArray(left) || !Array.isArray(right) ||
      left.length !== right.length
    ) return false;
    return left.every((item, index) => jsonEqual(item, right[index]));
  }
  if (!isRecord(left) || !isRecord(right)) return false;
  const leftKeys = Object.keys(left).sort();
  const rightKeys = Object.keys(right).sort();
  if (
    leftKeys.length !== rightKeys.length ||
    leftKeys.some((key, index) => key !== rightKeys[index])
  ) {
    return false;
  }
  return leftKeys.every((key) => jsonEqual(left[key], right[key]));
}

function byteLength(value: unknown): number {
  return new TextEncoder().encode(JSON.stringify(value)).length;
}

/**
 * Validates a PnS task request before it reaches persistence.
 * V1 accepts only reviewed named presets; daily_quests is the sole bounded-claims scenario.
 * Arbitrary/custom steps fail closed.
 */
export function validatePnsTaskCreate(input: unknown): PnsValidationResult {
  const errors: PnsValidationError[] = [];
  const fail = (code: string, message: string) =>
    errors.push({ code, message });

  if (!isRecord(input)) {
    return {
      ok: false,
      errors: [{
        code: "invalid_request",
        message: "Request must be a JSON object.",
      }],
    };
  }
  if (byteLength(input) > PNS_TASK_PAYLOAD_MAX_BYTES) {
    fail("payload_too_large", "Task request exceeds the 32 KiB limit.");
  }
  if (
    !hasExactKeys(input, [
      "schema_version",
      "task_type",
      "idempotency_key",
      "payload",
    ])
  ) {
    fail(
      "invalid_request_fields",
      "Request contains missing or unknown fields.",
    );
  }
  if (input.schema_version !== PNS_TASK_SCHEMA_VERSION) {
    fail(
      "unsupported_schema_version",
      "Unsupported task request schema version.",
    );
  }
  if (
    typeof input.idempotency_key !== "string" ||
    !IDEMPOTENCY_PATTERN.test(input.idempotency_key)
  ) {
    fail(
      "invalid_idempotency_key",
      "Idempotency key must be 8–128 safe ASCII characters.",
    );
  }
  if (typeof input.task_type !== "string" || !TASK_TYPES.has(input.task_type)) {
    fail(
      "unsupported_task_type",
      "Task type is not enabled in PnS Orchestrator v1.",
    );
  }

  const payload = input.payload;
  if (!isRecord(payload)) {
    fail("invalid_payload", "Task payload must be a JSON object.");
    return { ok: false, errors };
  }
  if (
    !hasExactKeys(payload, [
      "schema_version",
      "game_package",
      "scenario_name",
      "safety_class",
      "steps",
    ])
  ) {
    fail(
      "invalid_payload_fields",
      "Task payload contains missing or unknown fields.",
    );
  }
  if (payload.schema_version !== PNS_TASK_SCHEMA_VERSION) {
    fail(
      "unsupported_payload_schema",
      "Unsupported task payload schema version.",
    );
  }
  if (
    typeof payload.game_package !== "string" ||
    !PACKAGE_PATTERN.test(payload.game_package)
  ) {
    fail(
      "invalid_game_package",
      "game_package must be a valid Android package name.",
    );
  }
  // Safety is derived from the reviewed preset, never trusted from caller input.
  const expectedSafety =
    typeof payload.scenario_name === "string" &&
      Object.hasOwn(PNS_SCENARIOS, payload.scenario_name)
      ? PNS_SCENARIOS[payload.scenario_name].safety
      : "read_only";
  if (payload.safety_class !== expectedSafety) {
    fail(
      "safety_class_not_allowed",
      "Safety class does not match the reviewed scenario.",
    );
  }

  const scenarioName = payload.scenario_name;
  if (
    typeof scenarioName !== "string" || !Object.hasOwn(PNS_SCENARIOS, scenarioName)
  ) {
    fail(
      "unknown_scenario",
      "Scenario is not present in the reviewed PnS catalog.",
    );
  } else {
    const expectedTaskType =
      PNS_TASK_TYPE_BY_SCENARIO[scenarioName as PnsScenarioName];
    if (input.task_type !== expectedTaskType) {
      fail(
        "task_scenario_mismatch",
        "Task type does not match the selected scenario.",
      );
    }
    if (
      typeof payload.game_package === "string" &&
      PACKAGE_PATTERN.test(payload.game_package)
    ) {
      const expectedSteps = buildPnsScenario(scenarioName, payload.game_package);
      if (
        !expectedSteps || !Array.isArray(payload.steps) ||
        !jsonEqual(payload.steps, expectedSteps)
      ) {
        fail(
          "scenario_steps_mismatch",
          "Steps must exactly match the reviewed PnS scenario preset.",
        );
      }
    }
  }

  if (errors.length > 0) return { ok: false, errors };

  return {
    ok: true,
    value: input as unknown as PnsTaskCreateRequest,
  };
}
