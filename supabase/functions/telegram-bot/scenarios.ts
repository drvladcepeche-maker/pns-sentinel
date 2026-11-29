export type ScenarioStep = Record<string, unknown>;

export type ScenarioDefinition = {
  title: string;
  description: string;
  safety: "read_only";
  steps: (gamePackage: string) => ScenarioStep[];
};

// Presets contain navigation and observation only. They never spend resources,
// upgrade buildings, train troops, purchase items, start battles, or move units.
export const SCENARIOS: Record<string, ScenarioDefinition> = {
  city_check: {
    title: "Проверка города",
    description: "Запуск игры, проверка городского экрана и снимок интерфейса.",
    safety: "read_only",
    steps: (gamePackage) => [
      { type: "launch_app", package_name: gamePackage },
      { type: "wait", duration_ms: 8000 },
      { type: "assert_screen", category: "city" },
      { type: "capture_ui" },
    ],
  },
  screen_snapshot: {
    title: "Снимок текущего экрана",
    description: "Запуск игры и получение снимка интерфейса без нажатий.",
    safety: "read_only",
    steps: (gamePackage) => [
      { type: "launch_app", package_name: gamePackage },
      { type: "wait", duration_ms: 8000 },
      { type: "capture_ui" },
    ],
  },
  shooter_camp_roundtrip: {
    title: "Лагерь стрелков — полный цикл",
    description: "Проверенный маршрут: город → карточка здания → возврат в город; два снимка интерфейса.",
    safety: "read_only",
    steps: (gamePackage) => [
      { type: "launch_app", package_name: gamePackage },
      { type: "wait", duration_ms: 8000 },
      { type: "assert_screen", category: "city" },
      { type: "tap_coordinates", x: 363, y: 625 },
      { type: "wait", duration_ms: 1000 },
      { type: "tap_coordinates", x: 234, y: 730 },
      { type: "wait", duration_ms: 1000 },
      { type: "assert_screen", category: "building" },
      { type: "capture_ui" },
      { type: "back" },
      { type: "back" },
      { type: "wait", duration_ms: 500 },
      { type: "tap_coordinates", x: 200, y: 900 },
      { type: "wait", duration_ms: 800 },
      { type: "assert_screen", category: "city" },
      { type: "capture_ui" },
    ],
  },
};

export function listScenarioNames(): string[] {
  return Object.keys(SCENARIOS);
}

export function buildScenario(name: string, gamePackage: string): ScenarioStep[] | null {
  const scenario = SCENARIOS[name];
  if (!scenario) return null;
  return scenario.steps(gamePackage).map((step) => ({ ...step }));
}
