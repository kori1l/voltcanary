/** Query string with the filters that are set; an empty value or "all" means no filter. */
export function filterQuery(filters: object) {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(filters))
    if (value !== undefined && value !== "" && value !== "all") search.set(key, String(value));
  return search.size ? `?${search}` : "";
}
