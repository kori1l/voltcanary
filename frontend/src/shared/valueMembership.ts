/** Checks an external value without widening the declared domain set. */
export function isOneOf<T>(value: unknown, values: readonly T[]): value is T {
  return values.some((candidate) => candidate === value);
}
