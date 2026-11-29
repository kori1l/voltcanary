import fixtures from "./fixtures/ru.json";

/** Multilingual user input and server-response fixtures stay outside executable source. */
export function russianFixture(key: keyof typeof fixtures): string {
  return fixtures[key];
}
