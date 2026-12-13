/** Pure role policy shared by callable handlers and unit tests. Unknown roles fail closed. */
export type KlyroStaffRole = "owner" | "admin" | "moderator" | "support";

export function canHandleReports(role: unknown): boolean {
  return role === "owner" || role === "moderator";
}

export function canModerateAccounts(role: unknown): boolean {
  return role === "owner" || role === "admin";
}

export function canUseSupportTools(role: unknown): boolean {
  return role === "owner" || role === "support";
}
