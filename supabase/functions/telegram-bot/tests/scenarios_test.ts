import { assertEquals } from "jsr:@std/assert";
import { buildScenario, listScenarioNames, SCENARIOS } from "../scenarios.ts";

Deno.test("Telegram has no game scenario catalog", () => {
  assertEquals(Object.keys(SCENARIOS), []);
  assertEquals(listScenarioNames(), []);
  assertEquals(buildScenario("daily_quests", "com.global.ztmslg"), null);
  assertEquals(buildScenario("city_check", "com.global.ztmslg"), null);
});

[executed on device: Debian (eb4108a3-7d1c-4c16-8ebb-3e44f93e76dc)]