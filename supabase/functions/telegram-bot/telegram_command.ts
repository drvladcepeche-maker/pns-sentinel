export type ParsedTelegramCommand = {
  name: string;
  addressedTo: string | null;
  args: string;
};

export function parseTelegramCommand(
  text: string,
): ParsedTelegramCommand | null {
  const match = text.trim().match(
    /^\/([a-z0-9_]+)(?:@([a-z0-9_]+))?(?:\s+([\s\S]*))?$/i,
  );
  if (!match) return null;
  return {
    name: match[1].toLowerCase(),
    addressedTo: match[2]?.toLowerCase() ?? null,
    args: match[3]?.trim() ?? "",
  };
}

export function isPrivateTelegramChat(
  telegramUserId: number | undefined,
  chatId: number | undefined,
): telegramUserId is number {
  return typeof telegramUserId === "number" &&
    Number.isSafeInteger(telegramUserId) &&
    chatId === telegramUserId;
}

const PRIVATE_ONLY_COMMANDS = new Set([
  "myid",
  "settings",
  "set",
  "point",
  "scenario",
  "worker_status",
  "tasks",
  "daily",
  "register_worker",
  "rotate_worker",
  "telegram_match",
  "telegram_status",
  "sherlock",
  "sherlock_status",
  "sherlock_history",
]);

export function requiresPrivateChat(command: string): boolean {
  return PRIVATE_ONLY_COMMANDS.has(command.toLowerCase());
}

export function isCommandAllowedInChat(
  command: string,
  telegramUserId: number | undefined,
  chatId: number | undefined,
): boolean {
  return !requiresPrivateChat(command) ||
    isPrivateTelegramChat(telegramUserId, chatId);
}

export function isCommandAddressedToBot(
  addressedTo: string | null,
  botUsername = "PnsSurvival_bot",
): boolean {
  return addressedTo === null ||
    addressedTo.replace(/^@/, "").toLowerCase() ===
      botUsername.replace(/^@/, "").toLowerCase();
}

// Telegram is a communication relay only. It must never create game tasks,
// configure game actions, calibrate taps, or enroll/revoke a game executor.
const DISABLED_GAME_CONTROL_COMMANDS = new Set([
  "settings",
  "set",
  "point",
  "scenario",
  "scenarios",
  "daily",
  "register_worker",
  "rotate_worker",
  "telegram_match",
  "telegram_status",
  "sherlock",
  "sherlock_status",
  "sherlock_history",
  "myid",
]);

export function isGameControlCommand(command: string): boolean {
  return DISABLED_GAME_CONTROL_COMMANDS.has(command.toLowerCase());
}

[executed on device: Debian (eb4108a3-7d1c-4c16-8ebb-3e44f93e76dc)]