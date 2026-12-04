// Deliberately independent from the PnS Orchestrator scenario catalog.
// Telegram has no game-scenario catalog and cannot enqueue game actions.
export type TelegramScenario = {
  title: string;
  description: string;
};

export const SCENARIOS: Readonly<Record<string, TelegramScenario>> = Object.freeze({});

export function listScenarioNames(): string[] {
  return [];
}

export function buildScenario(_name: string, _gamePackage: string): unknown[] | null {
  return null;
}
