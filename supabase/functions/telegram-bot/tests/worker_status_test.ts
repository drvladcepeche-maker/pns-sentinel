import { assertEquals } from "jsr:@std/assert";
import { formatWorkerStatus, type WorkerDeviceStatus } from "../worker_status.ts";

const base: WorkerDeviceStatus = {
  worker_id: "android_12345",
  label: "Android worker",
  enabled: true,
  last_seen_at: "2026-11-29T14:00:00.000Z",
  capabilities: {
    client_package: "com.psurvival.worker.migrated",
    client_version: "1.0.4-migration-guard",
  },
};

Deno.test("reports an unregistered Worker without querying or exposing secrets", () => {
  assertEquals(
    formatWorkerStatus(null, Date.parse("2026-11-29T14:01:00.000Z")),
    "Android Worker не зарегистрирован. Для регистрации используй /register_worker.",
  );
});

Deno.test("reports disabled Worker without claiming it is active", () => {
  const result = formatWorkerStatus({ ...base, enabled: false }, Date.parse("2026-11-29T14:00:30.000Z"));
  assertEquals(result.includes("Android Worker: отключён"), true);
  assertEquals(result.includes("Состояние: исполнитель отключён"), true);
  assertEquals(result.includes("Состояние: активен"), false);
});

Deno.test("reports fresh Worker connection as active", () => {
  const result = formatWorkerStatus(base, Date.parse("2026-11-29T14:00:30.000Z"));
  assertEquals(result.includes("Состояние: активен."), true);
  assertEquals(result.includes("Клиент: com.psurvival.worker.migrated / 1.0.4-migration-guard"), true);
});

Deno.test("reports delayed and stale connections conservatively", () => {
  const delayed = formatWorkerStatus(base, Date.parse("2026-11-29T14:02:00.000Z"));
  const stale = formatWorkerStatus(base, Date.parse("2026-11-29T14:06:00.000Z"));
  assertEquals(delayed.includes("связь задерживается"), true);
  assertEquals(stale.includes("нет свежей связи более 5 минут"), true);
});

Deno.test("handles missing and malformed last-seen timestamps", () => {
  const missing = formatWorkerStatus({ ...base, last_seen_at: null });
  const malformed = formatWorkerStatus({ ...base, last_seen_at: "not-a-date" });
  assertEquals(missing.includes("ещё не выходил на связь"), true);
  assertEquals(malformed.includes("время последней связи некорректно"), true);
});
