import { assertEquals } from "jsr:@std/assert";
import { buildScenario, listScenarioNames, SCENARIOS } from "../scenarios.ts";

Deno.test("Telegram has no game scenario catalog", () => {
  assertEquals(Object.keys(SCENARIOS), []);
  assertEquals(listScenarioNames(), []);
  assertEquals(buildScenario("daily_quests", "com.global.ztmslg"), null);
  assertEquals(buildScenario("city_check", "com.global.ztmslg"), null);
});
