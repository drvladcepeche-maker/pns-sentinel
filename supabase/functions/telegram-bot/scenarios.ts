export type ScenarioStep = Record<string, unknown>;

export type ScenarioDefinition = {
  title: string;
  description: string;
  safety: "read_only";
  steps: (gamePackage: string) => ScenarioStep[];
};

function inspectSection(
  gamePackage: string,
  menuWord: string,
  category: string,
): ScenarioStep[] {
  return [
    { type: "launch_app", package_name: gamePackage },
    { type: "wait", duration_ms: 8000 },
    { type: "assert_screen", category: "city" },
    { type: "tap_ocr_word", text: menuWord },
    { type: "wait", duration_ms: 1200 },
    { type: "assert_screen", category },
    { type: "capture_ui" },
    { type: "back" },
    { type: "wait", duration_ms: 500 },
    { type: "assert_screen", category: "city" },
    { type: "capture_ui" },
  ];
}

// Presets contain navigation and observation only. They never claim rewards,
// upgrade buildings, train troops, spend resources, purchase items, start battles,
// or move units. OCR taps must be unique and confidence-qualified on the device.
export const SCENARIOS: Record<string, ScenarioDefinition> = {
  city_check: {
    title: "Обзор города",
    description: "Открывает город, подтверждает экран и собирает видимые показатели интерфейса.",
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
    description: "Запускает выбранную игру и сохраняет видимый текст интерфейса без нажатий.",
    safety: "read_only",
    steps: (gamePackage) => [
      { type: "launch_app", package_name: gamePackage },
      { type: "wait", duration_ms: 8000 },
      { type: "capture_ui" },
    ],
  },
  quests_overview: {
    title: "Ежедневные и основные задания",
    description: "Открывает раздел «Задания», считывает прогресс и возвращается в город. Награды не забирает.",
    safety: "read_only",
    steps: (gamePackage) => inspectSection(gamePackage, "Задания", "quests"),
  },
  events_overview: {
    title: "События",
    description: "Открывает раздел событий, считывает этапы и очки, затем возвращается в город.",
    safety: "read_only",
    steps: (gamePackage) => inspectSection(gamePackage, "События", "events"),
  },
  heroes_overview: {
    title: "Герои",
    description: "Открывает список героев и считывает доступные сведения. Не меняет состав и навыки.",
    safety: "read_only",
    steps: (gamePackage) => inspectSection(gamePackage, "Герои", "heroes"),
  },
  world_map_overview: {
    title: "Карта мира",
    description: "Открывает карту и считывает видимую информацию. Не выбирает цель и не отправляет марш.",
    safety: "read_only",
    steps: (gamePackage) => inspectSection(gamePackage, "Карта", "map"),
  },
  shooter_camp_roundtrip: {
    title: "Лагерь стрелков — маршрут",
    description: "Проверенный маршрут: город → карточка здания → возврат в город; без улучшения и траты ресурсов.",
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
