export interface SavedOpportunityRow {
  id: number
  [key: string]: unknown
}

/** Keep the confirmed server version available even if the next list refresh fails. */
export function mergeSavedOpportunity<T extends SavedOpportunityRow>(rows: T[], saved: T): T[] {
  const index = rows.findIndex(row => row.id === saved.id)
  if (index < 0) return [saved, ...rows]
  return rows.map((row, i) => i === index ? { ...row, ...saved } : row)
}
