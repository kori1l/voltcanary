/** Hours and minutes of an instant in the user's locale. */
export function formatShortTime(value: string) {
  return new Date(value).toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
}
