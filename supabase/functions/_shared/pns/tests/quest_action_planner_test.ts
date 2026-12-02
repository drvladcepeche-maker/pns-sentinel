import { assertEquals } from "jsr:@std/assert";
import { planDailyQuestActions, validateQuestObservations, type QuestObservation } from "../quest_action_planner.ts";

Deno.test("maps recognized daily quests to declarative gameplay intents", () => {
  const observations: QuestObservation[] = [
    { quest_id: "q1", title: "Улучшите Здание 1 раз(а)", current: 0, required: 1, recognized_operation: "upgrade" },
    { quest_id: "q2", title: "Улучшите Технологию 1 раз(а)", current: 0, required: 1, recognized_operation: "research" },
    { quest_id: "q3", title: "Обучите Боец x250", current: 0, required: 250, recognized_operation: "train" },
  ];
  const plan = planDailyQuestActions(observations);
  assertEquals(["upgrade_building", "research_technology", "train_troops"], plan.map((x) => x.operation));
  assertEquals(["proposed", "proposed", "proposed"], plan.map((x) => x.disposition));
});

Deno.test("blocks explicitly forbidden purchase and speedup quests", () => {
  const plan = planDailyQuestActions([
    { quest_id: "q1", title: "Купите Ящик x1", current: 0, required: 1, recognized_operation: "forbidden" },
    { quest_id: "q2", title: "Ускорьте предметами на 180 мин.", current: 0, required: 180, recognized_operation: "forbidden" },
    { quest_id: "q3", title: "Стимулируйте Производство", current: 0, required: 1, recognized_operation: "collect" },
  ]);
  assertEquals(["blocked", "blocked", "blocked"], plan.map((x) => x.disposition));
  assertEquals("quest_action_forbidden_by_user_policy", plan[0].reason);
  assertEquals("production_stimulation_cost_not_reviewed", plan[2].reason);
});

Deno.test("marks complete quests and blocks unknown operations", () => {
  const plan = planDailyQuestActions([
    { quest_id: "q1", title: "Помогите Союзникам", current: 10, required: 10, recognized_operation: "alliance_help" },
    { quest_id: "q2", title: "Дуэль Героев", current: 0, required: 3, recognized_operation: "unknown" },
  ]);
  assertEquals("already_complete", plan[0].disposition);
  assertEquals("blocked", plan[1].disposition);
  assertEquals("quest_operation_not_supported", plan[1].reason);
});

Deno.test("blocks duplicate IDs and invalid progress", () => {
  const plan = planDailyQuestActions([
    { quest_id: "q1", title: "A", current: 0, required: 1, recognized_operation: "upgrade" },
    { quest_id: "q1", title: "B", current: 0, required: 1, recognized_operation: "train" },
    { quest_id: "q3", title: "C", current: -1, required: 1, recognized_operation: "gather" },
  ]);
  assertEquals("proposed", plan[0].disposition);
  assertEquals("blocked", plan[1].disposition);
  assertEquals("blocked", plan[2].disposition);
});


Deno.test("accepts over-target game progress as already complete", () => {
  const plan = planDailyQuestActions([
    { quest_id: "q1", title: "Обучите Боец x250", current: 810, required: 250, recognized_operation: "train" },
    { quest_id: "q2", title: "Помогите Союзникам", current: 12, required: 10, recognized_operation: "alliance_help" },
  ]);
  assertEquals(["already_complete", "already_complete"], plan.map((x) => x.disposition));
});

Deno.test("blocks production stimulation even if a client mislabels it as collection", () => {
  const plan = planDailyQuestActions([
    { quest_id: "q1", title: "Стимулируйте Производство Ресурсного Здания", current: 0, required: 1, recognized_operation: "collect" },
  ]);
  assertEquals("blocked", plan[0].disposition);
  assertEquals("production_stimulation_cost_not_reviewed", plan[0].reason);
});

Deno.test("validates exact observed quest row contract", () => {
  const valid = [{
    quest_id: "daily-1",
    title: "Улучшите Здание 1 раз(а)",
    current: 0,
    required: 1,
    recognized_operation: "upgrade",
  }];
  assertEquals(true, validateQuestObservations(valid));
  assertEquals(false, validateQuestObservations([...valid, { ...valid[0], extra: true }]));
  assertEquals(false, validateQuestObservations([{ ...valid[0], recognized_operation: "buy_pack" }]));
  assertEquals(false, validateQuestObservations("not-an-array"));
});
