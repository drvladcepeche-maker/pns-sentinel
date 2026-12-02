export type QuestOperation =
  | "start_building"
  | "upgrade_building"
  | "research_technology"
  | "train_troops"
  | "gather_resources"
  | "alliance_help"
  | "claim_free_reward"
  | "collect_production";

export type QuestObservation = {
  quest_id: string;
  title: string;
  current: number;
  required: number;
  recognized_operation:
    | "build"
    | "upgrade"
    | "research"
    | "train"
    | "gather"
    | "alliance_help"
    | "claim"
    | "collect"
    | "forbidden"
    | "unknown";
};

export type QuestActionIntent = {
  quest_id: string;
  operation: QuestOperation | null;
  target: string;
  expected_progress: { current: number; required: number };
  disposition: "proposed" | "already_complete" | "blocked";
  reason: string;
};

const OPERATION_MAP: Record<QuestObservation["recognized_operation"], QuestOperation | null> = {
  build: "start_building",
  upgrade: "upgrade_building",
  research: "research_technology",
  train: "train_troops",
  gather: "gather_resources",
  alliance_help: "alliance_help",
  claim: "claim_free_reward",
  collect: "collect_production",
  forbidden: null,
  unknown: null,
};

export function planDailyQuestActions(
  observations: QuestObservation[],
): QuestActionIntent[] {
  const seen = new Set<string>();
  return observations.map((quest) => {
    const id = quest.quest_id.trim();
    if (!id || seen.has(id)) {
      return {
        quest_id: id || "invalid",
        operation: null,
        target: quest.title.slice(0, 120),
        expected_progress: { current: quest.current, required: quest.required },
        disposition: "blocked",
        reason: "missing_or_duplicate_quest_id",
      };
    }
    seen.add(id);
    if (
      !Number.isSafeInteger(quest.current) ||
      !Number.isSafeInteger(quest.required) ||
      quest.current < 0 ||
      quest.required <= 0 ||
      quest.current > quest.required
    ) {
      return {
        quest_id: id,
        operation: null,
        target: quest.title.slice(0, 120),
        expected_progress: { current: quest.current, required: quest.required },
        disposition: "blocked",
        reason: "invalid_quest_progress",
      };
    }
    if (quest.current >= quest.required) {
      return {
        quest_id: id,
        operation: OPERATION_MAP[quest.recognized_operation],
        target: quest.title.slice(0, 120),
        expected_progress: { current: quest.current, required: quest.required },
        disposition: "already_complete",
        reason: "quest_already_complete",
      };
    }
    const normalizedTitle = quest.title.toLocaleLowerCase("ru-RU").replaceAll("ё", "е");
    const forbiddenTitle = [
      "купите ящик", "совершите покупку", "покупка в руинном магазине",
      "покупка в редкоземельном магазине", "покупка в магазине альянса",
      "ускорьте предметами", "используйте ресурсный предмет",
      "используйте выносливость", "используйте очки действия",
    ].some((marker) => normalizedTitle.includes(marker));
    if (forbiddenTitle || quest.recognized_operation === "forbidden") {
      return {
        quest_id: id,
        operation: null,
        target: quest.title.slice(0, 120),
        expected_progress: { current: quest.current, required: quest.required },
        disposition: "blocked",
        reason: "quest_action_forbidden_by_user_policy",
      };
    }
    if (normalizedTitle.includes("стимулируйте производство ресурсного здания")) {
      return {
        quest_id: id,
        operation: null,
        target: quest.title.slice(0, 120),
        expected_progress: { current: quest.current, required: quest.required },
        disposition: "blocked",
        reason: "production_stimulation_cost_not_reviewed",
      };
    }
    const operation = OPERATION_MAP[quest.recognized_operation];
    if (!operation) {
      return {
        quest_id: id,
        operation: null,
        target: quest.title.slice(0, 120),
        expected_progress: { current: quest.current, required: quest.required },
        disposition: "blocked",
        reason: "quest_operation_not_supported",
      };
    }
    return {
      quest_id: id,
      operation,
      target: quest.title.slice(0, 120),
      expected_progress: { current: quest.current, required: quest.required },
      disposition: "proposed",
      reason: "orchestrator_proposed_worker_must_verify",
    };
  });
}

const RECOGNIZED_OPERATIONS = new Set([
  "build", "upgrade", "research", "train", "gather",
  "alliance_help", "claim", "collect", "forbidden", "unknown",
]);

export function validateQuestObservations(value: unknown): value is QuestObservation[] {
  if (!Array.isArray(value) || value.length > 30) return false;
  return value.every((item) => {
    if (!item || typeof item !== "object" || Array.isArray(item)) return false;
    const row = item as Record<string, unknown>;
    return Object.keys(row).sort().join(",") ===
        ["current", "quest_id", "recognized_operation", "required", "title"].sort().join(",") &&
      typeof row.quest_id === "string" && row.quest_id.length > 0 && row.quest_id.length <= 128 &&
      typeof row.title === "string" && row.title.length > 0 && row.title.length <= 200 &&
      typeof row.current === "number" && Number.isSafeInteger(row.current) &&
      typeof row.required === "number" && Number.isSafeInteger(row.required) &&
      typeof row.recognized_operation === "string" &&
      RECOGNIZED_OPERATIONS.has(row.recognized_operation);
  });
}
