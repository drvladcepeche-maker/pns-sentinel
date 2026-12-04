import { assertEquals } from "jsr:@std/assert";
import {
  isCommandAddressedToBot,
  isCommandAllowedInChat,
  isGameControlCommand,
  isPrivateTelegramChat,
  parseTelegramCommand,
  requiresPrivateChat,
} from "../telegram_command.ts";

Deno.test("parses a command without arguments", () => {
  assertEquals(parseTelegramCommand("/status"), {
    name: "status",
    addressedTo: null,
    args: "",
  });
});

Deno.test("parses bot-addressed commands and preserves the full argument string", () => {
  assertEquals(
    parseTelegramCommand("/scenario@PnsSurvival_bot Shooter_Camp_Roundtrip"),
    {
      name: "scenario",
      addressedTo: "pnssurvival_bot",
      args: "Shooter_Camp_Roundtrip",
    },
  );
});

Deno.test("normalizes command names and trims argument whitespace", () => {
  assertEquals(parseTelegramCommand("  /SCENARIO   city_check  "), {
    name: "scenario",
    addressedTo: null,
    args: "city_check",
  });
});

Deno.test("rejects plain text and malformed commands", () => {
  assertEquals(parseTelegramCommand("scenario city_check"), null);
  assertEquals(parseTelegramCommand("//scenario city_check"), null);
  assertEquals(parseTelegramCommand("/scenario-name city_check"), null);
});

Deno.test("private chat requires the sender ID to equal the chat ID", () => {
  assertEquals(isPrivateTelegramChat(12345, 12345), true);
  assertEquals(isPrivateTelegramChat(12345, -12345), false);
  assertEquals(isPrivateTelegramChat(undefined, 12345), false);
  assertEquals(isPrivateTelegramChat(12345, undefined), false);
  assertEquals(isPrivateTelegramChat(1.5, 1.5), false);
});

Deno.test("personal profile and job commands require a private chat", () => {
  for (
    const command of [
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
    ]
  ) {
    assertEquals(requiresPrivateChat(command), true, command);
  }
});

Deno.test("public informational commands remain available outside private chats", () => {
  for (
    const command of [
      "start",
      "help",
      "about",
      "status",
      "scenarios",
      "unknown",
    ]
  ) {
    assertEquals(requiresPrivateChat(command), false, command);
  }
  assertEquals(requiresPrivateChat("SETTINGS"), true);
});

Deno.test("chat authorization denies personal commands in groups and permits them in private chats", () => {
  assertEquals(isCommandAllowedInChat("settings", 12345, -10012345), false);
  assertEquals(isCommandAllowedInChat("daily", 12345, -10012345), false);
  assertEquals(isCommandAllowedInChat("settings", 12345, 12345), true);
  assertEquals(isCommandAllowedInChat("daily", 12345, 12345), true);
  assertEquals(isCommandAllowedInChat("settings", undefined, 12345), false);
});

Deno.test("chat authorization keeps informational commands available in groups", () => {
  assertEquals(isCommandAllowedInChat("help", 12345, -10012345), true);
  assertEquals(isCommandAllowedInChat("scenarios", 12345, -10012345), true);
});

Deno.test("accepts unaddressed and correctly addressed bot commands only", () => {
  assertEquals(isCommandAddressedToBot(null), true);
  assertEquals(isCommandAddressedToBot("pnssurvival_bot"), true);
  assertEquals(isCommandAddressedToBot("PnsSurvival_bot"), true);
  assertEquals(
    isCommandAddressedToBot("@PnsSurvival_bot", "@PnsSurvival_bot"),
    true,
  );
  assertEquals(isCommandAddressedToBot("another_bot"), false);
  assertEquals(
    isCommandAddressedToBot("another_bot", "PnsSurvival_bot"),
    false,
  );
});

Deno.test("Telegram game-control commands are denied regardless of chat context", () => {
  for (
    const command of [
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
    ]
  ) {
    assertEquals(isGameControlCommand(command), true, command);
    assertEquals(isGameControlCommand(command.toUpperCase()), true, command);
  }
  for (
    const command of [
      "start",
      "help",
      "status",
      "tasks",
      "worker_status",
      "about",
      "reply",
    ]
  ) {
    assertEquals(isGameControlCommand(command), false, command);
  }
});

[executed on device: Debian (eb4108a3-7d1c-4c16-8ebb-3e44f93e76dc)]