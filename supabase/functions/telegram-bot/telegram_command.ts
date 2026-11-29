export type ParsedTelegramCommand = {
  name: string;
  addressedTo: string | null;
  args: string;
};

export function parseTelegramCommand(text: string): ParsedTelegramCommand | null {
  const match = text.trim().match(/^\/([a-z0-9_]+)(?:@([a-z0-9_]+))?(?:\s+([\s\S]*))?$/i);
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
