export type WorkerDeviceStatus = {
  worker_id: string;
  label: string;
  enabled: boolean;
  last_seen_at: string | null;
  capabilities?: Record<string, unknown> | null;
};

export function formatWorkerStatus(
  device: WorkerDeviceStatus | null,
  nowMs = Date.now(),
): string {
  if (!device) return "Android Worker не зарегистрирован. Для регистрации используй /register_worker.";

  const lines = [
    "Android Worker: " + (device.enabled ? "включён" : "отключён"),
    "Worker ID: " + device.worker_id,
    "Устройство: " + device.label,
  ];

  if (!device.enabled) {
    lines.push("Состояние: исполнитель отключён; задания не должны запускаться.");
    return lines.join("\n");
  }

  if (!device.last_seen_at) {
    lines.push("Состояние: ещё не выходил на связь.");
    return lines.join("\n");
  }

  const lastSeenMs = Date.parse(device.last_seen_at);
  if (!Number.isFinite(lastSeenMs)) {
    lines.push("Состояние: время последней связи некорректно.");
    return lines.join("\n");
  }

  const ageSeconds = Math.max(0, Math.floor((nowMs - lastSeenMs) / 1000));
  const ageText = ageSeconds < 60
    ? ageSeconds + " с назад"
    : ageSeconds < 3600
    ? Math.floor(ageSeconds / 60) + " мин назад"
    : Math.floor(ageSeconds / 3600) + " ч назад";
  lines.push("Последняя связь: " + ageText);

  if (ageSeconds <= 60) {
    lines.push("Состояние: активен.");
  } else if (ageSeconds <= 300) {
    lines.push("Состояние: связь задерживается; перед запуском проверь доступность телефона.");
  } else {
    lines.push("Состояние: нет свежей связи более 5 минут; игровые задания запускать не следует.");
  }

  const capabilities = device.capabilities && typeof device.capabilities === "object"
    ? device.capabilities
    : {};
  const clientPackage = typeof capabilities.client_package === "string"
    ? capabilities.client_package
    : "";
  const clientVersion = typeof capabilities.client_version === "string"
    ? capabilities.client_version
    : "";
  if (clientPackage || clientVersion) {
    lines.push("Клиент: " + [clientPackage, clientVersion].filter(Boolean).join(" / "));
  }

  return lines.join("\n");
}
