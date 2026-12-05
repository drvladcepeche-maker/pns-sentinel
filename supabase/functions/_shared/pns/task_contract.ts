import { buildScenario, SCENARIOS, type ScenarioStep } from "./scenarios.ts";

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
  field_exploration: "explore_field",
  resource_march: "send_resource_march",
  daily_quest_action: "execute_daily_quest_action",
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
    safety_class: "read_only" | "bounded_claims" | "interactive_ui";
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


export const MIN_INTERACTIVE_WORKER_VERSION = "1.0.16-pns-sentinel";

/** Interactive tasks are unavailable until every enabled owner Worker can validate them. */
export function isInteractiveWorkerCompatible(
  capabilities: unknown,
  gamePackage: string,
): boolean {
  if (!isRecord(capabilities)) return false;
  if (
    capabilities.protocol !== "pns-worker/0.1" ||
    capabilities.game_package !== gamePackage ||
    typeof capabilities.app_version !== "string"
  ) return false;
  const match = capabilities.app_version.match(/^([0-9]+)[.]([0-9]+)[.]([0-9]+)-pns-sentinel$/);
  if (!match) return false;
  const actual = match.slice(1).map(Number);
  const minimum = [1, 0, 16];
  for (let index = 0; index < minimum.length; index++) {
    if (actual[index] > minimum[index]) return true;
    if (actual[index] < minimum[index]) return false;
  }
  return true;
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

const INTERACTIVE_SCREEN_CATEGORIES = new Set([
  "city", "building", "quests", "map", "heroes", "alliance", "mail", "events", "battle",
]);
const BLOCKED_SELECTOR_TERMS = [
  "купить", "покуп", "магазин", "премиум", "алмаз",
  "diamond", "gem", "buy", "purchase", "store", "shop", "vip", "pack", "bundle",
];

function exactStepKeys(
  step: Record<string, unknown>,
  required: string[],
  optional: string[] = [],
): boolean {
  const keys = Object.keys(step);
  return required.every((key) => keys.includes(key)) &&
    keys.every((key) => required.includes(key) || optional.includes(key));
}

function safeInteractiveSelector(value: string): boolean {
  const normalized = value.toLowerCase().replaceAll("ё", "е");
  return !BLOCKED_SELECTOR_TERMS.some((term) => normalized.includes(term));
}

/**
 * Dynamic interactive tasks are deliberately narrower than arbitrary UI macros:
 * only known UI primitives, a fresh observation before each action, bounded waits,
 * a final post-action observation, and scenario-specific map/quest checks are accepted.
 */
function validateInteractiveSteps(
  scenarioName: string,
  rawSteps: unknown,
  gamePackage: string,
): string | null {
  if (!Array.isArray(rawSteps) || rawSteps.length < 1 || rawSteps.length > 30) {
    return "Interactive scenario must contain 1–30 steps.";
  }

  const allowedActions = new Set([
    "back", "tap_text", "tap_description", "tap_ocr_word",
    "tap_coordinates", "tap_relative", "tap_point", "swipe",
  ]);
  let observed = false;
  let observationAgeMs = 0;
  let actionCount = 0;
  let observationCount = 0;
  let postActionObservation = false;
  let gatherActionSeen = false;
  let mapBeforeGather = false;
  let mapAfterGather = false;
  let questBeforeGather = false;
  let questAfterGather = false;

  const consumeAction = (): string | null => {
    if (!observed || observationAgeMs > 5_000) {
      return "Capture or classify a fresh screen before every interactive action.";
    }
    actionCount++;
    observed = false;
    observationAgeMs = 0;
    postActionObservation = false;
    return null;
  };
  const checkSelector = (value: unknown): string | null => {
    if (typeof value !== "string" || value.trim().length < 1 || value.length > 120) {
      return "Interactive selectors must be non-empty strings up to 120 characters.";
    }
    if (!safeInteractiveSelector(value)) {
      return "Purchase, premium, shop, and currency selectors are blocked.";
    }
    const normalized = value.toLowerCase().replaceAll("ё", "е");
    if (["собрать", "сбор", "gather"].some((term) => normalized.includes(term))) {
      gatherActionSeen = true;
    }
    return null;
  };

  for (let index = 0; index < rawSteps.length; index++) {
    const step = rawSteps[index];
    if (!isRecord(step) || typeof step.type !== "string") {
      return `Interactive step ${index} must be an object with a type.`;
    }
    switch (step.type) {
      case "launch_app":
        if (!exactStepKeys(step, ["type", "package_name"]) ||
            step.package_name !== gamePackage) {
          return "launch_app must target only the selected game package.";
        }
        observed = false;
        observationAgeMs = 0;
        break;
      case "wait": {
        if (!exactStepKeys(step, ["type", "duration_ms"]) ||
            !Number.isInteger(step.duration_ms) ||
            (step.duration_ms as number) < 250 ||
            (step.duration_ms as number) > 10_000) {
          return "Interactive wait must be an integer between 250 and 10000 ms.";
        }
        if (observed) {
          observationAgeMs += step.duration_ms as number;
          if (observationAgeMs > 5_000) observed = false;
        }
        break;
      }
      case "capture_ui":
        if (!exactStepKeys(step, ["type"])) return "capture_ui has unexpected fields.";
        observed = true;
        observationAgeMs = 0;
        observationCount++;
        if (actionCount > 0) postActionObservation = true;
        break;
      case "ensure_city":
        if (!exactStepKeys(step, ["type"])) return "ensure_city has unexpected fields.";
        observed = true;
        observationAgeMs = 0;
        observationCount++;
        if (actionCount > 0) postActionObservation = true;
        break;
      case "assert_screen": {
        if (!exactStepKeys(step, ["type", "category"]) ||
            typeof step.category !== "string" ||
            !INTERACTIVE_SCREEN_CATEGORIES.has(step.category)) {
          return "assert_screen must use a supported screen category.";
        }
        observed = true;
        observationAgeMs = 0;
        observationCount++;
        if (actionCount > 0) postActionObservation = true;
        if (step.category === "map") {
          if (gatherActionSeen) mapAfterGather = true;
          else mapBeforeGather = true;
        }
        if (step.category === "quests") {
          if (gatherActionSeen) questAfterGather = true;
          else questBeforeGather = true;
        }
        break;
      }
      case "tap_text":
      case "tap_description":
      case "tap_ocr_word": {
        const key = step.type === "tap_description" ? "description" : "text";
        const optional = step.type === "tap_ocr_word" ? ["offset_x_px", "offset_y_px"] : [];
        if (!exactStepKeys(step, ["type", key], optional)) {
          return `${step.type} contains missing or unexpected fields.`;
        }
        const selectorError = checkSelector(step[key]);
        if (selectorError) return selectorError;
        if (step.type === "tap_ocr_word") {
          const word = (step.text as string).trim();
          if (word.includes(" ") || word.includes("\\n") ||
              (step.offset_x_px !== undefined && step.offset_x_px !== 0) ||
              (step.offset_y_px !== undefined && step.offset_y_px !== 0)) {
            return "tap_ocr_word requires one word and zero offsets.";
          }
        }
        const actionError = consumeAction();
        if (actionError) return actionError;
        break;
      }
      case "tap_coordinates":
      case "tap_relative":
      case "tap_point": {
        if (!exactStepKeys(step, ["type", "x", "y"]) ||
            !Number.isInteger(step.x) || !Number.isInteger(step.y) ||
            (step.x as number) < 0 || (step.x as number) > 10_000 ||
            (step.y as number) < 0 || (step.y as number) > 10_000) {
          return "Tap coordinates must be integers in the normalized 0–10000 range.";
        }
        const actionError = consumeAction();
        if (actionError) return actionError;
        break;
      }
      case "swipe": {
        if (!exactStepKeys(step, [
          "type", "start_x", "start_y", "end_x", "end_y", "duration_ms",
        ])) return "swipe contains missing or unexpected fields.";
        const coordinates = [step.start_x, step.start_y, step.end_x, step.end_y];
        if (coordinates.some((value) =>
          !Number.isInteger(value) || (value as number) < 0 || (value as number) > 10_000
        ) || !Number.isInteger(step.duration_ms) ||
          (step.duration_ms as number) < 100 || (step.duration_ms as number) > 10_000) {
          return "Swipe coordinates or duration are outside the supported range.";
        }
        const actionError = consumeAction();
        if (actionError) return actionError;
        break;
      }
      case "back": {
        if (!exactStepKeys(step, ["type"])) return "back has unexpected fields.";
        const actionError = consumeAction();
        if (actionError) return actionError;
        break;
      }
      default:
        return `Unsupported interactive step: ${step.type}.`;
    }
    if (allowedActions.has(step.type) && actionCount > 30) {
      return "Interactive action count exceeds the 30-step envelope.";
    }
  }

  if (actionCount < 1) return "Interactive scenario must contain at least one action.";
  if (!observed || !postActionObservation) {
    return "Interactive scenario must finish with a fresh observation after its last action.";
  }
  if (scenarioName === "resource_march") {
    if (actionCount < 2 || observationCount < 2 || !mapBeforeGather ||
        !mapAfterGather || !gatherActionSeen) {
      return "Resource march requires a reviewed map, a gather action, and a post-action map observation.";
    }
  }
  if (scenarioName === "daily_quest_action") {
    if (actionCount < 2 || !questBeforeGather || !mapBeforeGather ||
        !gatherActionSeen || !questAfterGather) {
      return "Daily quest action requires a quest observation, a resource gather action, and a post-action quest observation.";
    }
  }
  return null;
}

/**
 * Validates a PNS Sentinel task request before it reaches persistence.
 * V1 accepts reviewed fixed presets plus bounded observation-led interactive profiles; custom steps fail closed.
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
      "Task type is not enabled in PNS Sentinel v1.",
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
  const knownScenario = typeof payload.scenario_name === "string" &&
    Object.hasOwn(SCENARIOS, payload.scenario_name)
    ? SCENARIOS[payload.scenario_name]
    : null;
  const expectedSafety = knownScenario?.safety ?? "read_only";
  if (payload.safety_class !== expectedSafety) {
    fail(
      "safety_class_not_allowed",
      "Safety class does not match the reviewed scenario.",
    );
  }

  const scenarioName = payload.scenario_name;
  if (
    typeof scenarioName !== "string" || !Object.hasOwn(SCENARIOS, scenarioName)
  ) {
    fail(
      "unknown_scenario",
      "Scenario is not present in the reviewed PNS Sentinel catalog.",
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
      const scenario = SCENARIOS[scenarioName];
      if (scenario.interactive) {
        const interactiveError = validateInteractiveSteps(
          scenarioName,
          payload.steps,
          payload.game_package,
        );
        if (interactiveError) {
          fail("interactive_steps_invalid", interactiveError);
        }
      } else {
        const expectedSteps = buildScenario(scenarioName, payload.game_package);
        if (
          !expectedSteps || !Array.isArray(payload.steps) ||
          !jsonEqual(payload.steps, expectedSteps)
        ) {
          fail(
            "scenario_steps_mismatch",
            "Steps must exactly match the reviewed PNS Sentinel scenario preset.",
          );
        }
      }
    }
  }

  if (errors.length > 0) return { ok: false, errors };

  return {
    ok: true,
    value: input as unknown as PnsTaskCreateRequest,
  };
}
