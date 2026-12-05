import type { Child } from "./model";

const nameKey = (name: string) => name.normalize("NFKC").replace(/\s+/gu, "").toLocaleLowerCase("ko-KR");

/** Names are unique within a family; the same persisted child may keep its name. */
export function duplicateChildName(children: readonly Child[], registered: readonly Child[] = []): string | null {
  const seen = new Set<string>();
  for (const child of children) {
    const key = nameKey(child.name);
    if (!key) continue;
    if (seen.has(key) || registered.some(saved => saved.id !== child.id && nameKey(saved.name) === key)) return child.name.trim();
    seen.add(key);
  }
  return null;
}
